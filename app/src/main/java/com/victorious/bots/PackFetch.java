package com.victorious.bots;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;

/**
 * Owner-initiated HTTPS fetch of a pack or store index, pinned to a commit. No GitHub token is
 * stored or sent. Model text never goes through this path ({@link Gateway} is unused).
 */
public final class PackFetch {
  public static final int CONNECT_MS = 15_000, READ_MS = 20_000, MAX_REDIRECTS = 3;
  public static final String USER_AGENT = "VictorBots/0.2.0";

  /** One HTTP hop. Implementations must not follow redirects and must cap the body at {@code maxBytes}. */
  public interface Transport {
    Hop hop(String url, Map<String, String> headers, int maxBytes) throws Exception;
  }

  public static final class Hop {
    public final int status;
    public final String url, location;
    public final byte[] body;

    public Hop(int status, String url, String location, byte[] body) {
      this.status = status;
      this.url = url;
      this.location = location;
      this.body = body == null ? new byte[0] : body;
    }
  }

  /** A pack that has been fetched and validated but not yet written. Shown on the confirm screen. */
  public static final class Review {
    public final Packs.Source source;
    public final String commit, sha256, manifest;
    public final Packs.Pack pack;
    public final Packs.IndexEntry entry;
    public final Map<String, byte[]> files;
    /** Plain-English notes about avatars that could not be used. The bots keep their symbol. */
    public final List<String> avatarNotes;

    Review(Packs.Source source, String commit, String sha256, String manifest, Packs.Pack pack,
        Packs.IndexEntry entry, Map<String, byte[]> files, List<String> avatarNotes) {
      this.avatarNotes = Collections.unmodifiableList(avatarNotes);
      this.source = source;
      this.commit = commit;
      this.sha256 = sha256;
      this.manifest = manifest;
      this.pack = pack;
      this.entry = entry;
      this.files = files;
    }

    public static final String THIRD_PARTY_WARNING =
        "Warning: this pack is not from the official store (" + Packs.STORE_OWNER + "/" + Packs.STORE_REPO
            + "). Anyone can publish a GitHub repository, and this one has not been reviewed for the official store. Read every instruction below before you install.";

    /** The verified avatar image for this bot (PNG, digest, size and dimensions checked), or null. */
    public byte[] avatarFor(Packs.Bot bot) {
      if (bot == null || bot.avatar == null) return null;
      byte[] body = files.get(bot.avatar.file);
      return PackAvatar.problem(bot.avatar, body) == null ? body : null;
    }

    /** English confirm-screen text: source, commit, license, digests and full instructions. */
    public String text() {
      StringBuilder b = new StringBuilder();
      if (!Packs.isOfficial(source)) b.append(THIRD_PARTY_WARNING).append("\n\n");
      b.append("Source: ").append(source.slug()).append('\n');
      b.append("Commit: ").append(commit).append('\n');
      b.append("Pack: ").append(pack.name).append(" (").append(pack.id).append(") ").append(pack.version).append('\n');
      b.append("Author: ").append(pack.author).append('\n');
      b.append("License: ").append(pack.license).append('\n');
      b.append("Minimum app: ").append(pack.minAppVersion).append('\n');
      b.append("pack.json SHA-256: ").append(sha256).append('\n');
      if (entry != null) {
        for (Packs.FileHash f : entry.files) {
          if (!"pack.json".equals(f.path)) b.append(f.path).append(" SHA-256: ").append(f.sha256).append('\n');
        }
      }
      b.append('\n');
      b.append("This installs text instructions (and optional images) only. It gives the bot no tools and no permissions. Your policy still applies. Nothing is sent and no routine is switched on until you choose that later.\n");
      for (Packs.Bot bot : pack.bots) {
        b.append("\nBot: ").append(bot.name);
        if (bot.symbol != null && !bot.symbol.isEmpty()) b.append(" ").append(bot.symbol);
        b.append('\n');
        if (bot.description != null && !bot.description.isEmpty()) b.append(bot.description).append('\n');
        if (bot.avatar != null) {
          byte[] img = avatarFor(bot);
          if (img != null) b.append("Avatar: ").append(bot.avatar.file).append(" (PNG, ").append(img.length).append(" bytes, digest checked)\n");
          else b.append("Avatar: not used (see the note below); this bot keeps its symbol.\n");
        }
        b.append("Instructions:\n").append(bot.instructions).append('\n');
      }
      for (Packs.Template t : pack.routineTemplates) {
        b.append("\nRoutine template: ").append(t.title).append(" (").append(t.target).append(")\n");
        b.append(t.blurb).append('\n');
        b.append("Schedule: ").append(t.scheduleJson).append('\n');
        b.append("Instruction:\n").append(t.instruction).append('\n');
        b.append("Applying this template creates a routine that stays off until you switch it on.\n");
      }
      for (Packs.Style s : pack.styleProfiles) {
        b.append("\nWriting-style profile: ").append(s.name).append(" (").append(s.scope).append(")\n");
        for (String ex : s.examples) b.append("Example: ").append(ex).append('\n');
      }
      for (String n : avatarNotes) b.append("\nNote: ").append(n).append('\n');
      return b.toString().trim();
    }
  }

  public static String resolveCommit(Transport t, Packs.Source src, String ref) throws Exception {
    if (ref == null || ref.trim().isEmpty()) throw new IllegalArgumentException("A branch, tag or commit is required.");
    String r = ref.trim();
    if (r.matches("^[0-9A-Fa-f]{40}$")) return Packs.parseCommit(r);
    if (r.contains("/") || r.contains("..") || r.contains("\\") || r.contains("?") || r.contains("#")
        || r.indexOf('\u0000') >= 0)
      throw new IllegalArgumentException("Invalid branch or tag name.");
    String url = "https://api.github.com/repos/" + src.owner + "/" + src.repo + "/commits/" + enc(r);
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("Accept", "application/vnd.github.sha");
    byte[] body = get(t, url, 1024, headers);
    String sha = new String(body, StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
    return Packs.parseCommit(sha);
  }

  public static Packs.Index fetchIndex(Transport t, Packs.Source src, String commit, Packs.Errors err) throws Exception {
    String sha = Packs.parseCommit(commit);
    byte[] body = get(t, Packs.rawUrl(src, sha, "index.json"), Packs.MAX_INDEX_JSON, null);
    return Packs.parseIndex(new String(body, StandardCharsets.UTF_8), err);
  }

  public static Review fetchPack(Transport t, Packs.Source src, String commit, String packId, Packs.Index index, String appVersion, Packs.Errors err)
      throws Exception {
    if (!Packs.isSlug(packId)) throw new IllegalArgumentException("Invalid pack id.");
    String sha = Packs.parseCommit(commit);
    Packs.IndexEntry entry = index == null ? null : index.get(packId);
    if (index != null && entry == null) {
      err.add("The index at this commit does not list “" + packId + "”.");
      return null;
    }
    String rel = "packs/" + packId + "/pack.json";
    byte[] packBytes = get(t, Packs.rawUrl(src, sha, rel), Packs.MAX_PACK_JSON, null);
    String manifest = new String(packBytes, StandardCharsets.UTF_8);
    Packs.Pack pack = Packs.parseManifest(manifest, err);
    if (pack == null) return null;
    if (!pack.id.equals(packId)) err.add("The pack id does not match the folder name.");
    Map<String, byte[]> files = new LinkedHashMap<>();
    List<String> toFetch = new ArrayList<>();
    if (entry != null) {
      for (Packs.FileHash f : entry.files) if (!"pack.json".equals(f.path)) toFetch.add(f.path);
    } else {
      for (Packs.Bot b : pack.bots) if (b.avatar != null) toFetch.add(b.avatar.file);
    }
    List<String> notes = new ArrayList<>();
    for (String path : toFetch) {
      String safe = Packs.safeRepoPath(path);
      boolean avatar = false;
      for (Packs.Bot b : pack.bots) if (b.avatar != null && b.avatar.file.equals(safe)) avatar = true;
      try {
        files.put(safe, get(t, Packs.rawUrl(src, sha, "packs/" + packId + "/" + safe), Packs.MAX_AVATAR_BYTES, null));
      } catch (Exception e) {
        // A bad avatar never blocks the install: the bot keeps its symbol and the owner sees why.
        if (!avatar) throw e;
        notes.add("The avatar “" + safe + "” could not be fetched: " + (e.getMessage() == null ? "download failed" : e.getMessage()) + " It was not used.");
      }
    }
    Packs.verifyBytes(pack, packBytes, files, entry, err, notes);
    Packs.appNewEnough(pack.minAppVersion, appVersion, err);
    if (!err.ok()) return null;
    return new Review(src, sha, Packs.sha256(packBytes), manifest, pack, entry, Collections.unmodifiableMap(files), notes);
  }

  public static byte[] get(Transport t, String url, int maxBytes, Map<String, String> extraHeaders) throws Exception {
    String current = url;
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("User-Agent", USER_AGENT);
    headers.put("Accept", "*/*");
    if (extraHeaders != null) headers.putAll(extraHeaders);
    for (int i = 0; i <= MAX_REDIRECTS; i++) {
      checkUrl(current);
      Hop hop = t.hop(current, headers, maxBytes);
      if (hop == null) throw new IllegalArgumentException("No response from " + host(current) + ".");
      if (hop.status >= 300 && hop.status < 400) {
        if (hop.location == null || hop.location.isEmpty())
          throw new IllegalArgumentException("Redirect was missing a location.");
        current = resolveRedirect(current, hop.location);
        continue;
      }
      if (hop.status != 200)
        throw new IllegalArgumentException("Could not fetch the pack (" + hop.status + " from " + host(current) + ").");
      if (hop.body.length > maxBytes) throw new IllegalArgumentException("The file is larger than the size limit.");
      return hop.body;
    }
    throw new IllegalArgumentException("Too many redirects while fetching the pack.");
  }

  /** Default HTTPS transport. No certificate pin (public GitHub), no credentials, no automatic redirects. */
  public static Transport javaNet() {
    return (url, headers, maxBytes) -> {
      HttpsURLConnection c = null;
      try {
        c = (HttpsURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(CONNECT_MS);
        c.setReadTimeout(READ_MS);
        c.setRequestMethod("GET");
        c.setUseCaches(false);
        for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
        int status = c.getResponseCode();
        String loc = c.getHeaderField("Location");
        InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        byte[] body = in == null ? new byte[0] : readBounded(in, maxBytes);
        return new Hop(status, url, loc, body);
      } finally {
        if (c != null) c.disconnect();
      }
    };
  }

  static void checkUrl(String raw) {
    URI uri;
    try {
      uri = new URI(raw);
    } catch (Exception e) {
      throw new IllegalArgumentException("Invalid pack URL.");
    }
    if (!"https".equalsIgnoreCase(uri.getScheme())
        || uri.getUserInfo() != null
        || uri.getQuery() != null
        || uri.getFragment() != null
        || uri.getHost() == null)
      throw new IllegalArgumentException("Pack files must be fetched over HTTPS without credentials, query or fragment.");
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    if (!allowedHost(host)) throw new IllegalArgumentException("Packs can only be fetched from github.com.");
    String path = uri.getPath() == null ? "" : uri.getPath();
    if (path.contains("..") || path.contains("\\")) throw new IllegalArgumentException("Invalid pack file path.");
    if ("api.github.com".equals(host)) {
      // Only the unauthenticated commit-resolve endpoint is allowed, and never with a token.
      if (!path.matches("^/repos/[A-Za-z0-9._-]+/[A-Za-z0-9._-]+/commits/[A-Za-z0-9._\\-]+$"))
        throw new IllegalArgumentException("That GitHub API path is not allowed.");
    }
  }

  public static boolean allowedHost(String host) {
    if (host == null) return false;
    String h = host.toLowerCase(Locale.ROOT);
    return "github.com".equals(h) || "raw.githubusercontent.com".equals(h) || "api.github.com".equals(h);
  }

  private static String resolveRedirect(String current, String location) {
    URI next;
    try {
      URI base = new URI(current);
      next = base.resolve(location);
    } catch (Exception e) {
      throw new IllegalArgumentException("Invalid redirect.");
    }
    String out = next.toString();
    checkUrl(out);
    return out;
  }

  private static String host(String url) {
    try {
      return new URI(url).getHost();
    } catch (Exception e) {
      return "the server";
    }
  }

  private static String enc(String s) {
    try {
      return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    } catch (Exception e) {
      throw new IllegalArgumentException("Invalid branch or tag name.");
    }
  }

  static byte[] readBounded(InputStream in, int max) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] b = new byte[8192];
    int n;
    while ((n = in.read(b)) != -1) {
      if (out.size() + n > max) throw new IllegalArgumentException("The file is larger than the size limit.");
      out.write(b, 0, n);
    }
    return out.toByteArray();
  }

  private PackFetch() {}
}
