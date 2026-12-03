package com.victorious.bots;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * schemaVersion 1 pack and index validation. Pure Java: no network, no database, no Android.
 * See {@code docs/PACK_FORMAT.md}. Unknown fields are refused. Packs cannot set providers,
 * policy, tools or credentials.
 */
public final class Packs {
  public static final int SCHEMA = 1;
  public static final int MAX_PACK_JSON = 64 * 1024;
  public static final int MAX_INDEX_JSON = 256 * 1024;
  public static final int MAX_PACK_BYTES = 1024 * 1024;
  public static final int MAX_AVATAR_BYTES = 256 * 1024;
  public static final int MAX_AVATAR_PX = 512;
  public static final int MAX_BOTS = 8;
  public static final int MAX_TEMPLATES = 10;
  public static final int MAX_STYLES = 5;
  public static final String STORE_OWNER = "Victorious93";
  public static final String STORE_REPO = "victorbots-packs";

  static final Pattern SLUG = Pattern.compile("^[a-z][a-z0-9]*(-[a-z0-9]+)*$");
  static final Pattern SEMVER = Pattern.compile("^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)$");
  static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
  static final Pattern COMMIT = Pattern.compile("^[0-9a-f]{40}$");
  static final Pattern LICENSE = Pattern.compile("^[A-Za-z0-9][-A-Za-z0-9 .()+/]{0,63}$");
  static final Pattern TIME = Pattern.compile("^([01][0-9]|2[0-3]):[0-5][0-9]$");
  static final Pattern AVATAR_FILE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]*\\.png$");
  static final Pattern REPO = Pattern.compile("^[A-Za-z0-9]([A-Za-z0-9._-]*[A-Za-z0-9])?$");
  static final Pattern FILE_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]*$");

  private static final Set<String> ROOT_KEYS =
      set("schemaVersion", "id", "name", "description", "version", "author", "license",
          "minAppVersion", "bots", "routineTemplates", "styleProfiles", "parent");
  private static final Set<String> BOT_KEYS =
      set("id", "name", "description", "instructions", "symbol", "roleHint", "avatar");
  private static final Set<String> AVATAR_KEYS = set("file", "sha256");
  private static final Set<String> TEMPLATE_KEYS =
      set("id", "title", "blurb", "target", "instruction", "schedule");
  private static final Set<String> SCHEDULE_KEYS = set("type", "time", "days");
  private static final Set<String> STYLE_KEYS = set("name", "scope", "examples");
  private static final Set<String> PARENT_KEYS = set("id", "version", "repository", "commit");
  private static final Set<String> INDEX_ROOT_KEYS = set("schemaVersion", "packs");
  private static final Set<String> INDEX_ENTRY_KEYS =
      set("id", "name", "version", "description", "author", "license", "minAppVersion", "path",
          "sha256", "files");
  private static final Set<String> FILE_KEYS = set("path", "sha256");
  private static final Set<String> FORBIDDEN =
      set("apiKey", "api_key", "apikey", "token", "password", "secret", "endpoint", "base", "pin",
          "policy", "model", "profile", "profile_name", "reasoning", "project", "tool", "args",
          "uid", "enabled", "tz", "remote.command", "remote_command", "command");

  public static final class Errors {
    public final List<String> errors = new ArrayList<>();

    public boolean ok() {
      return errors.isEmpty();
    }

    void add(String m) {
      errors.add(m);
    }
  }

  public static final class Avatar {
    public final String file, sha256;

    Avatar(String file, String sha256) {
      this.file = file;
      this.sha256 = sha256;
    }
  }

  public static final class Bot {
    public final String id, name, description, instructions, symbol, roleHint;
    public final Avatar avatar;

    Bot(String id, String name, String description, String instructions, String symbol,
        String roleHint, Avatar avatar) {
      this.id = id;
      this.name = name;
      this.description = description;
      this.instructions = instructions;
      this.symbol = symbol;
      this.roleHint = roleHint;
      this.avatar = avatar;
    }
  }

  public static final class Template {
    public final String id, title, blurb, target, instruction, scheduleJson;

    Template(String id, String title, String blurb, String target, String instruction, String scheduleJson) {
      this.id = id;
      this.title = title;
      this.blurb = blurb;
      this.target = target;
      this.instruction = instruction;
      this.scheduleJson = scheduleJson;
    }
  }

  public static final class Style {
    public final String name, scope;
    public final List<String> examples;

    Style(String name, String scope, List<String> examples) {
      this.name = name;
      this.scope = scope;
      this.examples = examples;
    }
  }

  public static final class Parent {
    public final String id, version, repository, commit;

    Parent(String id, String version, String repository, String commit) {
      this.id = id;
      this.version = version;
      this.repository = repository;
      this.commit = commit;
    }
  }

  public static final class Pack {
    public final String id, name, description, version, author, license, minAppVersion;
    public final List<Bot> bots;
    public final List<Template> routineTemplates;
    public final List<Style> styleProfiles;
    public final Parent parent;

    Pack(String id, String name, String description, String version, String author, String license,
        String minAppVersion, List<Bot> bots, List<Template> routineTemplates, List<Style> styleProfiles,
        Parent parent) {
      this.id = id;
      this.name = name;
      this.description = description;
      this.version = version;
      this.author = author;
      this.license = license;
      this.minAppVersion = minAppVersion;
      this.bots = bots;
      this.routineTemplates = routineTemplates;
      this.styleProfiles = styleProfiles;
      this.parent = parent;
    }
  }

  public static final class FileHash {
    public final String path, sha256;

    FileHash(String path, String sha256) {
      this.path = path;
      this.sha256 = sha256;
    }
  }

  public static final class IndexEntry {
    public final String id, name, version, description, author, license, minAppVersion, path, sha256;
    public final List<FileHash> files;

    IndexEntry(String id, String name, String version, String description, String author, String license,
        String minAppVersion, String path, String sha256, List<FileHash> files) {
      this.id = id;
      this.name = name;
      this.version = version;
      this.description = description;
      this.author = author;
      this.license = license;
      this.minAppVersion = minAppVersion;
      this.path = path;
      this.sha256 = sha256;
      this.files = files;
    }
  }

  public static final class Index {
    public final List<IndexEntry> packs;

    Index(List<IndexEntry> packs) {
      this.packs = packs;
    }

    public IndexEntry get(String id) {
      for (IndexEntry e : packs) if (e.id.equals(id)) return e;
      return null;
    }
  }

  public static final class Source {
    public final String owner, repo;

    public Source(String owner, String repo) {
      this.owner = owner;
      this.repo = repo;
    }

    public String slug() {
      return owner + "/" + repo;
    }
  }

  public static Errors errors() {
    return new Errors();
  }

  /** Parses and validates a pack manifest. Returns null when {@code err} is not empty. */
  public static Pack parseManifest(String text, Errors err) {
    JSONObject o = object(text, MAX_PACK_JSON, "The pack file", err);
    if (o == null) return null;
    keys(o, ROOT_KEYS, "pack", err);
    if (integer(o, "schemaVersion", "pack", err) != SCHEMA) err.add("pack: schemaVersion must be " + SCHEMA);
    String id = slug(o, "id", "pack", err);
    String name = str(o, "name", 80, true, "pack", err);
    String description = str(o, "description", 240, true, "pack", err);
    String version = semver(o, "version", "pack", err);
    String author = str(o, "author", 80, true, "pack", err);
    String license = license(o, "pack", err);
    String minApp = semver(o, "minAppVersion", "pack", err);
    JSONArray botsRaw = arr(o, "bots", MAX_BOTS, true, "pack", err);
    List<Bot> bots = new ArrayList<>();
    Set<String> botIds = new LinkedHashSet<>();
    Set<String> botNames = new LinkedHashSet<>();
    if (botsRaw != null) {
      if (botsRaw.length() < 1) err.add("pack: bots must contain at least one bot");
      for (int i = 0; i < botsRaw.length(); i++) {
        Bot b = bot(item(botsRaw, i, "bots[" + i + "]", err), "bots[" + i + "]", err);
        if (b == null) continue;
        if (!botIds.add(b.id)) err.add("pack: duplicate bot id “" + b.id + "”");
        if (!botNames.add(b.name)) err.add("pack: duplicate bot name “" + b.name + "”");
        bots.add(b);
      }
    }
    List<Template> templates = new ArrayList<>();
    if (o.has("routineTemplates")) {
      JSONArray raw = arr(o, "routineTemplates", MAX_TEMPLATES, false, "pack", err);
      Set<String> ids = new LinkedHashSet<>();
      if (raw != null) {
        for (int i = 0; i < raw.length(); i++) {
          Template t = template(item(raw, i, "routineTemplates[" + i + "]", err), "routineTemplates[" + i + "]", err);
          if (t == null) continue;
          if (!ids.add(t.id)) err.add("pack: duplicate routine template id “" + t.id + "”");
          templates.add(t);
        }
      }
    }
    List<Style> styles = new ArrayList<>();
    if (o.has("styleProfiles")) {
      JSONArray raw = arr(o, "styleProfiles", MAX_STYLES, false, "pack", err);
      if (raw != null) {
        for (int i = 0; i < raw.length(); i++) {
          Style s = style(item(raw, i, "styleProfiles[" + i + "]", err), "styleProfiles[" + i + "]", err);
          if (s != null) styles.add(s);
        }
      }
    }
    Parent parent = null;
    if (o.has("parent")) {
      Object v = o.opt("parent");
      if (!(v instanceof JSONObject)) err.add("pack: parent must be an object");
      else parent = parent((JSONObject) v, err);
    }
    if (!err.ok()) return null;
    return new Pack(id, name, description, version, author, license, minApp,
        Collections.unmodifiableList(bots), Collections.unmodifiableList(templates),
        Collections.unmodifiableList(styles), parent);
  }

  public static Index parseIndex(String text, Errors err) {
    JSONObject o = object(text, MAX_INDEX_JSON, "The index file", err);
    if (o == null) return null;
    keys(o, INDEX_ROOT_KEYS, "index", err);
    if (integer(o, "schemaVersion", "index", err) != SCHEMA) err.add("index: schemaVersion must be " + SCHEMA);
    JSONArray raw = arr(o, "packs", 200, true, "index", err);
    List<IndexEntry> packs = new ArrayList<>();
    Set<String> ids = new LinkedHashSet<>();
    if (raw != null) {
      for (int i = 0; i < raw.length(); i++) {
        IndexEntry e = indexEntry(item(raw, i, "packs[" + i + "]", err), "packs[" + i + "]", err);
        if (e == null) continue;
        if (!ids.add(e.id)) err.add("index: duplicate pack id “" + e.id + "”");
        packs.add(e);
      }
    }
    if (!err.ok()) return null;
    return new Index(Collections.unmodifiableList(packs));
  }

  /**
   * Checks that {@code packJson} bytes and optional extra files match the manifest and, if present,
   * the index entry. Avatar image decode/size is left to the installer (needs a PNG decoder).
   */
  public static void verifyBytes(Pack pack, byte[] packJson, Map<String, byte[]> files, IndexEntry entry, Errors err) {
    verifyBytes(pack, packJson, files, entry, err, null);
  }

  /**
   * Like {@link #verifyBytes(Pack, byte[], Map, IndexEntry, Errors)}, but when {@code avatarNotes}
   * is non-null a problem with an avatar image (missing, too big, not a PNG, wrong digest, not
   * listed in the index) is added there as a plain-English note instead of failing the pack. The
   * bot then keeps its symbol. Everything else is still a hard error.
   */
  public static void verifyBytes(Pack pack, byte[] packJson, Map<String, byte[]> files, IndexEntry entry, Errors err, List<String> avatarNotes) {
    if (pack == null) {
      err.add("No pack to verify.");
      return;
    }
    if (packJson == null || packJson.length == 0) {
      err.add("pack.json is missing.");
      return;
    }
    if (packJson.length > MAX_PACK_JSON) err.add("pack.json is larger than 64 KB.");
    String packDigest = sha256(packJson);
    Map<String, byte[]> all = new LinkedHashMap<>();
    if (files != null) all.putAll(files);
    all.put("pack.json", packJson);
    long total = 0;
    for (byte[] b : all.values()) total += b == null ? 0 : b.length;
    if (total > MAX_PACK_BYTES) err.add("The pack is larger than 1 MB.");
    if (entry != null) {
      if (!entry.id.equals(pack.id)) err.add("Index id does not match the pack.");
      if (!entry.version.equals(pack.version)) err.add("Index version does not match the pack.");
      if (!entry.name.equals(pack.name)) err.add("Index name does not match the pack.");
      if (!entry.description.equals(pack.description)) err.add("Index description does not match the pack.");
      if (!entry.author.equals(pack.author)) err.add("Index author does not match the pack.");
      if (!entry.license.equals(pack.license)) err.add("Index license does not match the pack.");
      if (!entry.minAppVersion.equals(pack.minAppVersion)) err.add("Index minAppVersion does not match the pack.");
      if (!("packs/" + pack.id + "/").equals(entry.path)) err.add("Index path must be packs/" + pack.id + "/.");
      if (!packDigest.equals(entry.sha256)) err.add("Index sha256 does not match the bytes of pack.json.");
      Set<String> listed = new LinkedHashSet<>();
      boolean sawPack = false;
      for (FileHash f : entry.files) {
        if (!listed.add(f.path)) err.add("Index lists “" + f.path + "” more than once.");
        if ("pack.json".equals(f.path)) {
          sawPack = true;
          if (!packDigest.equals(f.sha256)) err.add("Index files sha256 for pack.json does not match the bytes.");
        } else {
          byte[] body = all.get(f.path);
          boolean soft = avatarNotes != null && isAvatarFile(pack, f.path);
          if (body == null) {
            if (!soft) err.add("Listed file “" + f.path + "” is missing.");
          } else if (!sha256(body).equals(f.sha256)) {
            if (soft) avatarNotes.add("The avatar “" + f.path + "” does not match the index digest, so it was not used.");
            else err.add("SHA-256 of “" + f.path + "” does not match the index.");
          }
        }
      }
      if (!sawPack) err.add("Index files must include pack.json.");
    }
    for (Bot b : pack.bots) {
      if (b.avatar == null) continue;
      Errors ae = avatarNotes == null ? err : errors();
      byte[] body = all.get(b.avatar.file);
      if (body == null) {
        ae.add("Avatar “" + b.avatar.file + "” is missing.");
        continue;
      }
      if (body.length > MAX_AVATAR_BYTES) ae.add("Avatar “" + b.avatar.file + "” is larger than 256 KB.");
      if (!sha256(body).equals(b.avatar.sha256)) ae.add("SHA-256 of “" + b.avatar.file + "” does not match the manifest.");
      pngSize(body, "Avatar “" + b.avatar.file + "”", ae);
      if (entry != null) {
        boolean listed = false;
        for (FileHash f : entry.files) if (f.path.equals(b.avatar.file)) listed = true;
        if (!listed) ae.add("Avatar “" + b.avatar.file + "” is not listed in the index.");
      }
      if (avatarNotes != null) for (String m : ae.errors) avatarNotes.add(m + " " + b.name + " keeps its symbol.");
    }
  }

  private static boolean isAvatarFile(Pack pack, String path) {
    for (Bot b : pack.bots) if (b.avatar != null && b.avatar.file.equals(path)) return true;
    return false;
  }

  /** True when the running app version is at least {@code minAppVersion}. */
  public static boolean appNewEnough(String minAppVersion, String appVersion, Errors err) {
    if (!SEMVER.matcher(minAppVersion == null ? "" : minAppVersion).matches()
        || !SEMVER.matcher(appVersion == null ? "" : appVersion).matches()) {
      err.add("Cannot compare app versions.");
      return false;
    }
    if (cmpSemver(appVersion, minAppVersion) < 0) {
      err.add("This pack needs VictorBots " + minAppVersion + " or newer (this app is " + appVersion + ").");
      return false;
    }
    return true;
  }

  public static int cmpSemver(String a, String b) {
    int[] aa = parts(a), bb = parts(b);
    for (int i = 0; i < 3; i++) {
      if (aa[i] != bb[i]) return aa[i] < bb[i] ? -1 : 1;
    }
    return 0;
  }

  public static String sha256(byte[] data) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
      StringBuilder b = new StringBuilder(64);
      for (byte x : d) b.append(String.format(Locale.ROOT, "%02x", x));
      return b.toString();
    } catch (Exception e) {
      throw new IllegalStateException("SHA-256 is not available.");
    }
  }

  public static String sha256(String utf8) {
    return sha256(utf8.getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Parses a GitHub repository reference: {@code owner/repo}, {@code https://github.com/owner/repo}
   * or the same with {@code .git}. No credentials, query, fragment, or other hosts.
   */
  public static Source parseRepo(String raw) {
    if (raw == null) throw new IllegalArgumentException("Enter a GitHub repository.");
    String s = raw.trim();
    if (s.isEmpty()) throw new IllegalArgumentException("Enter a GitHub repository.");
    if (s.indexOf('\u0000') >= 0) throw new IllegalArgumentException("Invalid repository.");
    String owner, repo;
    if (s.contains("://") || s.toLowerCase(Locale.ROOT).startsWith("github.com/")) {
      String url = s;
      if (url.toLowerCase(Locale.ROOT).startsWith("github.com/")) url = "https://" + url;
      java.net.URI uri;
      try {
        uri = new java.net.URI(url);
      } catch (java.net.URISyntaxException e) {
        throw new IllegalArgumentException("Invalid repository URL.");
      }
      if (!"https".equalsIgnoreCase(uri.getScheme())
          || uri.getUserInfo() != null
          || uri.getQuery() != null
          || uri.getFragment() != null)
        throw new IllegalArgumentException("Use an HTTPS GitHub URL without credentials, query or fragment.");
      if (!"github.com".equalsIgnoreCase(uri.getHost()))
        throw new IllegalArgumentException("Packs can only be installed from github.com.");
      String path = uri.getPath() == null ? "" : uri.getPath();
      while (path.startsWith("/")) path = path.substring(1);
      if (path.endsWith("/")) path = path.substring(0, path.length() - 1);
      String[] parts = path.split("/");
      if (parts.length < 2) throw new IllegalArgumentException("Enter a GitHub repository as owner/name.");
      // Ignore /tree/<ref> or /blob/... suffixes; the commit is supplied separately.
      owner = parts[0];
      repo = parts[1];
    } else {
      String[] parts = s.split("/");
      if (parts.length != 2) throw new IllegalArgumentException("Enter a GitHub repository as owner/name.");
      owner = parts[0];
      repo = parts[1];
    }
    if (repo.toLowerCase(Locale.ROOT).endsWith(".git")) repo = repo.substring(0, repo.length() - 4);
    if (!REPO.matcher(owner).matches() || !REPO.matcher(repo).matches())
      throw new IllegalArgumentException("Invalid GitHub owner or repository name.");
    if (owner.equalsIgnoreCase(".") || repo.equalsIgnoreCase(".") || owner.equals("..") || repo.equals(".."))
      throw new IllegalArgumentException("Invalid GitHub owner or repository name.");
    return new Source(owner, repo);
  }

  /** Normalises a full Git commit SHA to lowercase 40 hex digits. */
  public static String parseCommit(String raw) {
    if (raw == null || raw.trim().isEmpty()) throw new IllegalArgumentException("A commit SHA is required.");
    String s = raw.trim().toLowerCase(Locale.ROOT);
    if (!COMMIT.matcher(s).matches()) throw new IllegalArgumentException("Pin the pack to a 40-character commit SHA.");
    return s;
  }

  /** Raw file URL at a pinned commit. {@code rel} is a path such as {@code index.json} or {@code packs/id/pack.json}. */
  public static String rawUrl(Source src, String commit, String rel) {
    String path = safeRepoPath(rel);
    String sha = parseCommit(commit);
    return "https://raw.githubusercontent.com/" + src.owner + "/" + src.repo + "/" + sha + "/" + path;
  }

  public static String commitUrl(Source src, String commit) {
    return "https://github.com/" + src.owner + "/" + src.repo + "/tree/" + parseCommit(commit);
  }

  public static boolean allowedFetchHost(String host) {
    if (host == null) return false;
    String h = host.toLowerCase(Locale.ROOT);
    return "github.com".equals(h) || "raw.githubusercontent.com".equals(h);
  }

  /** Pack-relative or repo-relative path with no traversal. */
  public static String safeRepoPath(String rel) {
    if (rel == null || rel.isEmpty()) throw new IllegalArgumentException("A file path is required.");
    String p = rel.trim();
    if (p.startsWith("/") || p.contains("\\") || p.contains(":") || p.contains(".."))
      throw new IllegalArgumentException("Invalid pack file path.");
    String[] parts = p.split("/");
    if (parts.length == 0 || parts.length > 6) throw new IllegalArgumentException("Invalid pack file path.");
    for (String part : parts) {
      if (part.isEmpty() || part.equals(".") || part.equals("..") || !FILE_NAME.matcher(part).matches())
        throw new IllegalArgumentException("Invalid pack file path.");
    }
    return p;
  }

  /** PNG signature and IHDR width/height. Returns {width,height} or null when {@code err} is filled. */
  public static int[] pngSize(byte[] data, String label, Errors err) {
    if (data == null || data.length < 24) {
      err.add(label + " is not a PNG image.");
      return null;
    }
    byte[] sig = new byte[] {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
    for (int i = 0; i < 8; i++) {
      if (data[i] != sig[i]) {
        err.add(label + " is not a PNG image.");
        return null;
      }
    }
    // IHDR must be the first chunk: 13-byte length, type IHDR, then 4+4 dimensions.
    int len = ((data[8] & 0xff) << 24) | ((data[9] & 0xff) << 16) | ((data[10] & 0xff) << 8) | (data[11] & 0xff);
    if (len != 13 || data[12] != 'I' || data[13] != 'H' || data[14] != 'D' || data[15] != 'R') {
      err.add(label + " is not a valid PNG.");
      return null;
    }
    int w = ((data[16] & 0xff) << 24) | ((data[17] & 0xff) << 16) | ((data[18] & 0xff) << 8) | (data[19] & 0xff);
    int h = ((data[20] & 0xff) << 24) | ((data[21] & 0xff) << 16) | ((data[22] & 0xff) << 8) | (data[23] & 0xff);
    if (w <= 0 || h <= 0 || w > MAX_AVATAR_PX || h > MAX_AVATAR_PX) {
      err.add(label + " must be at most " + MAX_AVATAR_PX + "×" + MAX_AVATAR_PX + " pixels.");
      return null;
    }
    return new int[] {w, h};
  }

  /** True for the official store, {@code Victorious93/victorbots-packs} (GitHub names are case-insensitive). */
  public static boolean isOfficial(Source src) {
    return src != null && STORE_OWNER.equalsIgnoreCase(src.owner) && STORE_REPO.equalsIgnoreCase(src.repo);
  }

  public static boolean isSlug(String id) {
    return id != null && id.length() >= 2 && id.length() <= 64 && SLUG.matcher(id).matches();
  }

  // ------------------------------------------------------------------ internals

  private static int[] parts(String v) {
    String[] s = v.split("\\.");
    return new int[] {Integer.parseInt(s[0]), Integer.parseInt(s[1]), Integer.parseInt(s[2])};
  }

  private static JSONObject object(String text, int max, String label, Errors err) {
    if (text == null || text.isEmpty()) {
      err.add(label + " is missing.");
      return null;
    }
    if (text.length() > max) {
      err.add(label + " is too large.");
      return null;
    }
    try {
      JSONObject o = new JSONObject(text);
      return o;
    } catch (JSONException e) {
      err.add(label + " is not valid JSON.");
      return null;
    }
  }

  private static void keys(JSONObject o, Set<String> allowed, String where, Errors err) {
    Iterator<String> it = o.keys();
    while (it.hasNext()) {
      String k = it.next();
      if (FORBIDDEN.contains(k)) err.add(where + ": field “" + k + "” is not allowed in a pack");
      else if (!allowed.contains(k)) err.add(where + ": unknown field “" + k + "”");
    }
  }

  private static String str(JSONObject o, String k, int max, boolean required, String where, Errors err) {
    Object v = o.opt(k);
    if (v == null || v == JSONObject.NULL) {
      if (required) err.add(where + ": missing " + k);
      return "";
    }
    if (!(v instanceof String)) {
      err.add(where + ": " + k + " must be text");
      return "";
    }
    String s = (String) v;
    if (s.indexOf('\u0000') >= 0) err.add(where + ": " + k + " contains a NUL character");
    if (required && s.trim().isEmpty()) err.add(where + ": " + k + " is required");
    if (s.length() > max) err.add(where + ": " + k + " is longer than " + max + " characters");
    return s;
  }

  private static String slug(JSONObject o, String k, String where, Errors err) {
    String s = str(o, k, 64, true, where, err);
    if (!s.isEmpty() && !isSlug(s)) err.add(where + ": " + k + " must be a kebab-case id of 2–64 characters");
    return s;
  }

  private static String semver(JSONObject o, String k, String where, Errors err) {
    String s = str(o, k, 32, true, where, err);
    if (!s.isEmpty() && !SEMVER.matcher(s).matches()) err.add(where + ": " + k + " must be a MAJOR.MINOR.PATCH version");
    return s;
  }

  private static String license(JSONObject o, String where, Errors err) {
    String s = str(o, "license", 64, true, where, err);
    if (!s.isEmpty() && !LICENSE.matcher(s).matches()) err.add(where + ": license must be an SPDX identifier");
    return s;
  }

  private static int integer(JSONObject o, String k, String where, Errors err) {
    Object v = o.opt(k);
    if (v == null || v == JSONObject.NULL) {
      err.add(where + ": missing " + k);
      return -1;
    }
    if (v instanceof Integer || v instanceof Long) return ((Number) v).intValue();
    err.add(where + ": " + k + " must be an integer");
    return -1;
  }

  private static JSONArray arr(JSONObject o, String k, int max, boolean required, String where, Errors err) {
    Object v = o.opt(k);
    if (v == null || v == JSONObject.NULL) {
      if (required) err.add(where + ": missing " + k);
      return required ? null : new JSONArray();
    }
    if (!(v instanceof JSONArray)) {
      err.add(where + ": " + k + " must be a list");
      return null;
    }
    JSONArray a = (JSONArray) v;
    if (a.length() > max) {
      err.add(where + ": " + k + " has " + a.length() + " entries; the limit is " + max);
      return null;
    }
    return a;
  }

  private static JSONObject item(JSONArray a, int i, String where, Errors err) {
    Object v = a.opt(i);
    if (!(v instanceof JSONObject)) {
      err.add(where + " must be an object");
      return null;
    }
    return (JSONObject) v;
  }

  private static Bot bot(JSONObject o, String where, Errors err) {
    if (o == null) return null;
    keys(o, BOT_KEYS, where, err);
    String id = slug(o, "id", where, err);
    String name = str(o, "name", 80, true, where, err);
    String description = str(o, "description", 240, false, where, err);
    String instructions = str(o, "instructions", Rules.MAX_INSTRUCTIONS, true, where, err);
    String symbol = str(o, "symbol", 16, false, where, err);
    String hint = str(o, "roleHint", 300, false, where, err);
    Avatar avatar = null;
    if (o.has("avatar")) {
      Object v = o.opt("avatar");
      if (!(v instanceof JSONObject)) err.add(where + ": avatar must be an object");
      else {
        JSONObject a = (JSONObject) v;
        keys(a, AVATAR_KEYS, where + ".avatar", err);
        String file = str(a, "file", 80, true, where + ".avatar", err);
        String sha = str(a, "sha256", 64, true, where + ".avatar", err);
        if (!file.isEmpty() && !AVATAR_FILE.matcher(file).matches())
          err.add(where + ": avatar file must be a PNG name in the pack folder");
        if (!sha.isEmpty() && !SHA256.matcher(sha).matches())
          err.add(where + ": avatar sha256 must be 64 lowercase hex digits");
        avatar = new Avatar(file, sha);
      }
    }
    if (!err.ok() && id.isEmpty()) return null;
    return new Bot(id, name, description, instructions, symbol, hint, avatar);
  }

  private static Template template(JSONObject o, String where, Errors err) {
    if (o == null) return null;
    keys(o, TEMPLATE_KEYS, where, err);
    String id = slug(o, "id", where, err);
    String title = str(o, "title", 80, true, where, err);
    String blurb = str(o, "blurb", 240, true, where, err);
    String target = str(o, "target", 10, true, where, err);
    if (!target.isEmpty() && !"PHONE".equals(target) && !"PC".equals(target))
      err.add(where + ": target must be PHONE or PC");
    String instruction = str(o, "instruction", 4000, true, where, err);
    String scheduleJson = "";
    if (!o.has("schedule")) err.add(where + ": missing schedule");
    else {
      Object v = o.opt("schedule");
      if (!(v instanceof JSONObject)) err.add(where + ": schedule must be an object");
      else {
        JSONObject s = (JSONObject) v;
        keys(s, SCHEDULE_KEYS, where + ".schedule", err);
        String type = str(s, "type", 16, true, where + ".schedule", err);
        String time = str(s, "time", 8, true, where + ".schedule", err);
        if (!type.isEmpty() && !"daily".equals(type) && !"weekly".equals(type))
          err.add(where + ": schedule type must be daily or weekly");
        if (!time.isEmpty() && !TIME.matcher(time).matches())
          err.add(where + ": schedule time must be HH:MM");
        if ("weekly".equals(type)) {
          Object days = s.opt("days");
          if (!(days instanceof JSONArray) || ((JSONArray) days).length() < 1)
            err.add(where + ": weekly schedule needs a days list");
          else {
            JSONArray d = (JSONArray) days;
            Set<Integer> seen = new LinkedHashSet<>();
            for (int i = 0; i < d.length(); i++) {
              if (!(d.opt(i) instanceof Number)) {
                err.add(where + ": schedule days must be integers 0–6");
                break;
              }
              int n = ((Number) d.opt(i)).intValue();
              if (n < 0 || n > 6 || !seen.add(n)) err.add(where + ": schedule days must be unique integers 0–6");
            }
          }
        }
        try {
          scheduleJson = s.toString();
        } catch (Exception e) {
          err.add(where + ": invalid schedule");
        }
      }
    }
    return new Template(id, title, blurb, target, instruction, scheduleJson);
  }

  private static Style style(JSONObject o, String where, Errors err) {
    if (o == null) return null;
    keys(o, STYLE_KEYS, where, err);
    String name = str(o, "name", 80, true, where, err);
    String scope = str(o, "scope", 20, true, where, err);
    if (!scope.isEmpty() && !"global".equals(scope)) err.add(where + ": scope must be global");
    List<String> examples = new ArrayList<>();
    if (o.has("examples")) {
      JSONArray raw = arr(o, "examples", 50, false, where, err);
      if (raw != null) {
        for (int i = 0; i < raw.length(); i++) {
          Object v = raw.opt(i);
          if (!(v instanceof String)) {
            err.add(where + ": examples[" + i + "] must be text");
            continue;
          }
          String ex = (String) v;
          if (!StyleProfiles.acceptable(ex))
            err.add(where + ": examples[" + i + "] is not an allowed style example");
          else examples.add(ex);
        }
      }
    }
    return new Style(name, scope, Collections.unmodifiableList(examples));
  }

  private static Parent parent(JSONObject o, Errors err) {
    keys(o, PARENT_KEYS, "parent", err);
    String id = slug(o, "id", "parent", err);
    String version = semver(o, "version", "parent", err);
    String repository = str(o, "repository", 120, true, "parent", err);
    String commit = str(o, "commit", 40, true, "parent", err);
    if (!repository.isEmpty()) {
      try {
        parseRepo(repository);
      } catch (IllegalArgumentException e) {
        err.add("parent: " + e.getMessage());
      }
    }
    if (!commit.isEmpty() && !COMMIT.matcher(commit.toLowerCase(Locale.ROOT)).matches())
      err.add("parent: commit must be a 40-character SHA");
    else commit = commit.toLowerCase(Locale.ROOT);
    return new Parent(id, version, repository, commit);
  }

  private static IndexEntry indexEntry(JSONObject o, String where, Errors err) {
    if (o == null) return null;
    keys(o, INDEX_ENTRY_KEYS, where, err);
    String id = slug(o, "id", where, err);
    String name = str(o, "name", 80, true, where, err);
    String version = semver(o, "version", where, err);
    String description = str(o, "description", 240, true, where, err);
    String author = str(o, "author", 80, true, where, err);
    String license = license(o, where, err);
    String minApp = semver(o, "minAppVersion", where, err);
    String path = str(o, "path", 80, true, where, err);
    if (!path.isEmpty() && (id.isEmpty() || !("packs/" + id + "/").equals(path)))
      err.add(where + ": path must be packs/<id>/");
    String sha = str(o, "sha256", 64, true, where, err);
    if (!sha.isEmpty() && !SHA256.matcher(sha).matches())
      err.add(where + ": sha256 must be 64 lowercase hex digits");
    JSONArray raw = arr(o, "files", 16, true, where, err);
    List<FileHash> files = new ArrayList<>();
    if (raw != null) {
      for (int i = 0; i < raw.length(); i++) {
        JSONObject f = item(raw, i, where + ".files[" + i + "]", err);
        if (f == null) continue;
        keys(f, FILE_KEYS, where + ".files[" + i + "]", err);
        String fp = str(f, "path", 80, true, where + ".files[" + i + "]", err);
        String fs = str(f, "sha256", 64, true, where + ".files[" + i + "]", err);
        if (!fp.isEmpty()) {
          try {
            if (fp.contains("/")) throw new IllegalArgumentException("file names only");
            safeRepoPath(fp);
          } catch (IllegalArgumentException e) {
            err.add(where + ": invalid file path “" + fp + "”");
          }
        }
        if (!fs.isEmpty() && !SHA256.matcher(fs).matches())
          err.add(where + ": file sha256 must be 64 lowercase hex digits");
        files.add(new FileHash(fp, fs));
      }
    }
    return new IndexEntry(id, name, version, description, author, license, minApp, path, sha, Collections.unmodifiableList(files));
  }

  private static Set<String> set(String... s) {
    return new LinkedHashSet<>(Arrays.asList(s));
  }

  private Packs() {}
}
