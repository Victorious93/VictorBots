package com.victorious.bots;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Clone, Build-on and Publish-as-PR for bots, with lineage. Pure Java: no network, no Android.
 *
 * <p>Lineage is where a bot came from: the pack id, version, SHA-256 of the exact {@code pack.json}
 * bytes, repository and commit, plus the pack-local bot id. A bot that is still part of an installed
 * pack reads it from {@code pack_installs}; a clone, a build-on, and an edited pack bot kept after
 * uninstall carry it in {@code bots.lineage} (schema v7) so it survives the uninstall.
 *
 * <p>Publishing never writes to the network. {@link #export} produces a {@code pack.json} that passes
 * {@link Packs#parseManifest}; the UI copies it and opens GitHub's own web pages in the browser,
 * where the owner signs in, forks and opens the pull request. No GitHub token is involved.
 */
public final class PackLineage {
  public static final String KIND_INSTALLED = "installed";
  public static final String KIND_CLONE = "clone";
  public static final String KIND_BUILD_ON = "build-on";
  /** Exported packs only use schemaVersion 1 fields, which every pack-capable app reads. */
  public static final String MIN_APP = "0.2.0";
  /** Keep the browser URL short enough for Android intents and GitHub; longer packs are pasted. */
  public static final int MAX_PREFILL_URL = 7000;

  private static final Pattern NON_SLUG = Pattern.compile("[^a-z0-9]+");
  /** Same credential shapes the victorbots-packs CI validator refuses; checked before export. */
  private static final Pattern[] SECRETS = {
    Pattern.compile("\\bsk-[A-Za-z0-9_-]{16,}"),
    Pattern.compile("\\b(ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}"),
    Pattern.compile("\\bgithub_pat_[A-Za-z0-9_]{20,}"),
    Pattern.compile("\\b(AKIA|ASIA)[0-9A-Z]{16}\\b"),
    Pattern.compile("\\bAIza[0-9A-Za-z_-]{35}"),
    Pattern.compile("\\bxox[abposr]-[A-Za-z0-9-]{10,}"),
    Pattern.compile("\\bhf_[A-Za-z0-9]{30,}"),
    Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----"),
    Pattern.compile("(?i)\\bbearer\\s+[A-Za-z0-9._~+/-]{20,}=*"),
    Pattern.compile("(?i)\\b[a-z][a-z0-9+.-]*://[^/\\s:@]+:[^/\\s@]+@"),
  };
  private static final Pattern EXEC_URL = Pattern.compile(
      "(?i)\\b(?:https?|ftp|file)://\\S+?\\.(?:apk|aab|xapk|so|dex|jar|class|exe|msi|dll|bat|cmd|com|ps1|vbs|sh|bash|py|js|rb|pl|php|bin|run|deb|rpm|dmg|pkg|appimage|iso|img|zip|tar|gz|tgz|bz2|xz|7z|rar|zst)(?:[?#]\\S*)?(?=$|[\\s\"'<>)\\]])");

  /** Where a bot came from. {@code packSha256} is the digest of the exact pack.json bytes. */
  public static final class Lineage {
    public final String kind, packId, packVersion, packSha256, repository, commit, packBotId;
    /** True for a pack bot (or a copy of one) whose text was changed after install. */
    public final boolean edited;

    Lineage(String kind, String packId, String packVersion, String packSha256, String repository,
        String commit, String packBotId, boolean edited) {
      this.kind = kind;
      this.packId = packId;
      this.packVersion = packVersion;
      this.packSha256 = packSha256;
      this.repository = repository;
      this.commit = commit;
      this.packBotId = packBotId;
      this.edited = edited;
    }

    /** True when this lineage names a pack at a pinned commit, so it can be a {@code parent}. */
    public boolean hasPack() {
      return Packs.isSlug(packId) && !packVersion.isEmpty() && !repository.isEmpty() && Packs.COMMIT.matcher(commit).matches();
    }

    JSONObject json(String asKind) {
      try {
        return new JSONObject()
            .put("kind", asKind)
            .put("pack_id", packId)
            .put("pack_version", packVersion)
            .put("pack_sha256", packSha256)
            .put("repository", repository)
            .put("commit", commit)
            .put("pack_bot_id", packBotId);
      } catch (JSONException e) {
        throw new IllegalStateException(e);
      }
    }

    /** English one-liner for screens. */
    public String describe() {
      String what = KIND_CLONE.equals(kind) ? "Cloned from" : KIND_BUILD_ON.equals(kind) ? "Built on" : "From pack";
      String s = what + " " + packId + " " + packVersion + " (" + repository + " @ " + shortSha(commit) + ")";
      if (!packSha256.isEmpty()) s += "\npack.json SHA-256 " + packSha256;
      if (edited) s += "\nEdited since install";
      return s;
    }
  }

  /** What the owner enters before exporting. */
  public static final class Meta {
    public final String id, name, description, version, author, license;

    public Meta(String id, String name, String description, String version, String author, String license) {
      this.id = t(id);
      this.name = t(name);
      this.description = t(description);
      this.version = t(version);
      this.author = t(author);
      this.license = t(license);
    }
  }

  /** Lineage of a bot, or null when it never came from a pack. */
  public static Lineage of(Db db, long botId) {
    JSONObject b = db.one("SELECT pack_install,pack_bot_id,pack_modified,lineage FROM bots WHERE id=?", botId);
    if (b == null) throw new IllegalArgumentException("That bot no longer exists.");
    long install = b.optLong("pack_install");
    if (install != 0) {
      JSONObject r = db.one("SELECT * FROM pack_installs WHERE id=?", install);
      if (r != null)
        return new Lineage(KIND_INSTALLED, r.optString("pack_id"), r.optString("pack_version"), r.optString("sha256"),
            r.optString("repository"), r.optString("commit_sha"), b.optString("pack_bot_id"), b.optLong("pack_modified") == 1);
    }
    return parse(b.optString("lineage"), b.optLong("pack_modified") == 1);
  }

  static Lineage parse(String raw, boolean edited) {
    if (raw == null || raw.trim().isEmpty()) return null;
    try {
      JSONObject o = new JSONObject(raw);
      String kind = o.optString("kind");
      if (!KIND_INSTALLED.equals(kind) && !KIND_CLONE.equals(kind) && !KIND_BUILD_ON.equals(kind)) return null;
      return new Lineage(kind, o.optString("pack_id"), o.optString("pack_version"), o.optString("pack_sha256"),
          o.optString("repository"), o.optString("commit"), o.optString("pack_bot_id"), edited || o.optBoolean("edited"));
    } catch (JSONException e) {
      return null;
    }
  }

  /**
   * Clone or build on a bot. The copy is an independent local bot (new uid, not part of any pack
   * install, so a later uninstall never removes it) that records the source's pack lineage. It
   * copies the text, symbol, role hint, provider, model, reasoning and per-bot policy (policy can
   * only be stricter than yours). It does not copy chats, memories, connectors, the project or the
   * avatar image. Build-on starts as a draft name so the owner edits it next.
   */
  public static long copy(Db db, long botId, String kind) {
    if (!KIND_CLONE.equals(kind) && !KIND_BUILD_ON.equals(kind)) throw new IllegalArgumentException("Choose clone or build on.");
    JSONObject b = db.one("SELECT * FROM bots WHERE id=?", botId);
    if (b == null) throw new IllegalArgumentException("That bot no longer exists.");
    Lineage src = of(db, botId);
    String lineage = src == null ? "" : src.json(kind).toString();
    String suffix = KIND_CLONE.equals(kind) ? " (copy)" : " (new)";
    String name = uniqueName(db, b.optString("name"), suffix);
    Object profile = b.isNull("profile") ? null : (Object) b.optLong("profile");
    try {
      return db.tx(() -> db.insert(
          "INSERT INTO bots(name,description,instructions,avatar,image,uid,profile,model,policy,project,reasoning,role_hint,pack_install,pack_bot_id,pack_modified,lineage) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,0,?,0,?)",
          name,
          b.optString("description"),
          b.optString("instructions"),
          b.optString("avatar", "✦").isEmpty() ? "✦" : b.optString("avatar", "✦"),
          "",
          Ids.uid(),
          profile,
          b.optString("model"),
          b.optString("policy"),
          "",
          b.optString("reasoning"),
          b.optString("role_hint"),
          src == null ? "" : src.packBotId,
          lineage));
    } catch (Exception e) {
      if (e instanceof RuntimeException) throw (RuntimeException) e;
      throw new IllegalArgumentException("Could not copy the bot.");
    }
  }

  /**
   * Edit a bot's pack-visible text (the Edit button on the pack bot screen). Same limits as the bot
   * editor. A bot from an installed pack is then marked edited, so uninstall keeps it.
   */
  public static void edit(Db db, long botId, String name, String description, String instructions, String symbol, String roleHint) {
    if (db.one("SELECT id FROM bots WHERE id=?", botId) == null) throw new IllegalArgumentException("That bot no longer exists.");
    String n = t(name), d = t(description), i = t(instructions), a = t(symbol), h = t(roleHint);
    if (n.isEmpty()) throw new IllegalArgumentException("Name is required.");
    Rules.length(n, 80, "Name");
    if (i.isEmpty()) throw new IllegalArgumentException("Instructions are required.");
    Rules.length(i, Rules.MAX_INSTRUCTIONS, "Instructions");
    if (d.length() > 240 || a.length() > 16 || h.length() > 300)
      throw new IllegalArgumentException("Description (240), symbol (16) or role hint (300) is too long.");
    db.update("UPDATE bots SET name=?,description=?,instructions=?,avatar=?,role_hint=? WHERE id=?", n, d, i, a.isEmpty() ? "✦" : a, h, botId);
    PackInstall.markModified(db, botId);
  }

  /**
   * Called by uninstall for a pack bot that stays (edited, or has chats): keeps its lineage on the
   * bot so it can still be published with a {@code parent}.
   */
  static void keepAfterUninstall(Db db, long botId) {
    Lineage l = of(db, botId);
    if (l == null || !KIND_INSTALLED.equals(l.kind)) return;
    JSONObject j = l.json(KIND_INSTALLED);
    try {
      j.put("edited", l.edited);
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
    db.update("UPDATE bots SET lineage=? WHERE id=?", j.toString(), botId);
  }

  /** A kebab-case pack or bot id from a display name ("QA Auditor (copy)" → "qa-auditor-copy"). */
  public static String suggestId(String name) {
    String s = Normalizer.normalize(t(name), Normalizer.Form.NFKD).toLowerCase(Locale.ROOT);
    s = NON_SLUG.matcher(s).replaceAll("-");
    s = s.replaceAll("^-+|-+$", "");
    if (s.length() > 0 && !Character.isLetter(s.charAt(0))) s = "bot-" + s;
    if (s.length() > 60) s = s.substring(0, 60).replaceAll("-+$", "");
    if (s.length() < 2) s = "my-bot";
    return s;
  }

  /** Default publish form values for these bots. */
  public static Meta suggestMeta(Db db, List<Long> botIds) {
    if (botIds == null || botIds.isEmpty()) throw new IllegalArgumentException("Choose at least one bot.");
    JSONObject first = db.one("SELECT name,description FROM bots WHERE id=?", botIds.get(0));
    if (first == null) throw new IllegalArgumentException("That bot no longer exists.");
    Lineage l = of(db, botIds.get(0));
    String version = "1.0.0";
    if (l != null && l.hasPack() && KIND_INSTALLED.equals(l.kind)) version = bumpMinor(l.packVersion);
    String id = l != null && l.hasPack() && KIND_INSTALLED.equals(l.kind) ? l.packId : suggestId(first.optString("name"));
    String desc = first.optString("description").trim();
    if (desc.isEmpty()) desc = "A VictorBots pack.";
    return new Meta(id, first.optString("name"), desc.length() > 240 ? desc.substring(0, 240) : desc, version, "", "MIT");
  }

  /**
   * Builds a schemaVersion 1 {@code pack.json} from local bots. Only safe bot fields are written;
   * no provider, model, policy, project, connectors or memories. A {@code parent} is added from the
   * first bot with pack lineage. The result is re-validated with {@link Packs#parseManifest}, and
   * refused if any text looks like a credential or links to a program or archive.
   */
  public static String export(Db db, List<Long> botIds, Meta meta) {
    if (botIds == null || botIds.isEmpty()) throw new IllegalArgumentException("Choose at least one bot.");
    if (botIds.size() > Packs.MAX_BOTS) throw new IllegalArgumentException("A pack holds at most " + Packs.MAX_BOTS + " bots.");
    if (meta == null) throw new IllegalArgumentException("Fill in the pack details.");
    if (meta.author.isEmpty()) throw new IllegalArgumentException("Enter an author name (yours or a GitHub user name).");
    StringBuilder j = new StringBuilder();
    j.append("{\n");
    field(j, "schemaVersion", 1);
    field(j, "id", meta.id);
    field(j, "name", meta.name);
    field(j, "description", meta.description);
    field(j, "version", meta.version);
    field(j, "author", meta.author);
    field(j, "license", meta.license);
    field(j, "minAppVersion", MIN_APP);
    Lineage parent = null;
    Set<String> ids = new LinkedHashSet<>();
    List<String> bots = new ArrayList<>();
    for (long id : botIds) {
      JSONObject b = db.one("SELECT * FROM bots WHERE id=?", id);
      if (b == null) throw new IllegalArgumentException("A chosen bot no longer exists.");
      Lineage l = of(db, id);
      if (parent == null && l != null && l.hasPack()) parent = l;
      String bid = l != null && Packs.isSlug(l.packBotId) && KIND_INSTALLED.equals(l.kind) ? l.packBotId : suggestId(b.optString("name"));
      String base = bid;
      for (int n = 2; !ids.add(bid); n++) bid = trimId(base, "-" + n);
      StringBuilder o = new StringBuilder("    {\n");
      field(o, "id", bid, "      ");
      field(o, "name", t(b.optString("name")), "      ");
      if (!t(b.optString("description")).isEmpty()) field(o, "description", t(b.optString("description")), "      ");
      field(o, "instructions", t(b.optString("instructions")), "      ");
      if (!t(b.optString("avatar")).isEmpty()) field(o, "symbol", t(b.optString("avatar")), "      ");
      if (!t(b.optString("role_hint")).isEmpty()) field(o, "roleHint", t(b.optString("role_hint")), "      ");
      trimComma(o);
      o.append("    }");
      bots.add(o.toString());
    }
    j.append("  \"bots\": [\n");
    for (int i = 0; i < bots.size(); i++) j.append(bots.get(i)).append(i + 1 < bots.size() ? ",\n" : "\n");
    j.append("  ],\n");
    if (parent != null) {
      j.append("  \"parent\": {\n");
      field(j, "id", parent.packId, "    ");
      field(j, "version", parent.packVersion, "    ");
      field(j, "repository", parent.repository, "    ");
      field(j, "commit", parent.commit, "    ");
      trimComma(j);
      j.append("  },\n");
    }
    trimComma(j);
    j.append("}\n");
    String text = j.toString();
    for (Pattern p : SECRETS)
      if (p.matcher(text).find())
        throw new IllegalArgumentException("A bot's text looks like it contains a key or token. Remove it before publishing.");
    if (EXEC_URL.matcher(text).find())
      throw new IllegalArgumentException("A bot's text links to a program or archive. Packs cannot include those links.");
    Packs.Errors err = Packs.errors();
    if (Packs.parseManifest(text, err) == null || !err.ok())
      throw new IllegalArgumentException(err.errors.isEmpty() ? "The exported pack is not valid." : err.errors.get(0));
    return text;
  }

  /** The index.json entry a maintainer adds for this exact pack.json text. */
  public static String indexEntry(String packJson) {
    Packs.Errors err = Packs.errors();
    Packs.Pack p = Packs.parseManifest(packJson, err);
    if (p == null) throw new IllegalArgumentException(err.errors.isEmpty() ? "The pack is not valid." : err.errors.get(0));
    String sha = Packs.sha256(packJson);
    StringBuilder j = new StringBuilder("{\n");
    field(j, "id", p.id);
    field(j, "name", p.name);
    field(j, "version", p.version);
    field(j, "description", p.description);
    field(j, "author", p.author);
    field(j, "license", p.license);
    field(j, "minAppVersion", p.minAppVersion);
    field(j, "path", "packs/" + p.id + "/");
    field(j, "sha256", sha);
    j.append("  \"files\": [ { \"path\": \"pack.json\", \"sha256\": \"").append(sha).append("\" } ]\n}");
    return j.toString();
  }

  /**
   * GitHub's "new file" page in the store repository, with the file name filled in, and the
   * contents too when the URL stays short. GitHub offers to fork when you cannot write to the repo.
   * Opened in the browser by the UI; VictorBots itself sends nothing.
   */
  public static String newFileUrl(String packId, String packJson) {
    if (!Packs.isSlug(packId)) throw new IllegalArgumentException("The pack id must be kebab-case.");
    String base = "https://github.com/" + Packs.STORE_OWNER + "/" + Packs.STORE_REPO + "/new/main?filename="
        + enc("packs/" + packId + "/pack.json");
    if (packJson != null) {
      String full = base + "&value=" + enc(packJson);
      if (full.length() <= MAX_PREFILL_URL) return full;
    }
    return base;
  }

  public static boolean prefilled(String url) {
    return url != null && url.contains("&value=");
  }

  public static String forkUrl() {
    return "https://github.com/" + Packs.STORE_OWNER + "/" + Packs.STORE_REPO + "/fork";
  }

  /** Step-by-step text shown with the Publish buttons. */
  public static String steps(String packId, boolean prefilled) {
    return "1. Tap Copy pack.json.\n"
        + "2. Tap Open GitHub. Sign in there if asked. If you cannot write to " + Packs.STORE_OWNER + "/" + Packs.STORE_REPO
        + ", GitHub offers to fork it for you; accept.\n"
        + "3. The new file is packs/" + packId + "/pack.json. "
        + (prefilled ? "Its text is already filled in; check it matches." : "Paste the copied text into the file.") + "\n"
        + "4. Tap Commit changes (or Propose changes), then Create pull request.\n"
        + "5. In the pull request, add the index.json entry shown below (or ask a maintainer to). The repository's Validate packs check must pass before it can be merged.\n\n"
        + "VictorBots does not send anything to GitHub and stores no GitHub token. Everything happens in your browser.";
  }

  // ---------------------------------------------------------------- internals

  private static String bumpMinor(String v) {
    try {
      String[] p = v.split("\\.");
      return p[0] + "." + (Integer.parseInt(p[1]) + 1) + ".0";
    } catch (Exception e) {
      return "1.0.0";
    }
  }

  private static String uniqueName(Db db, String name, String suffix) {
    String n = t(name).isEmpty() ? "Bot" : t(name);
    for (int i = 1; i < 100; i++) {
      String s = i == 1 ? suffix : suffix.replace(")", " " + i + ")");
      String base = n.length() + s.length() > 80 ? n.substring(0, Math.max(1, 80 - s.length())) : n;
      String candidate = base + s;
      if (db.count("SELECT COUNT(*) n FROM bots WHERE name=?", candidate) == 0) return candidate;
    }
    throw new IllegalArgumentException("Too many copies of this bot already.");
  }

  private static String trimId(String base, String suffix) {
    String b = base.length() + suffix.length() > 64 ? base.substring(0, 64 - suffix.length()).replaceAll("-+$", "") : base;
    return b + suffix;
  }

  private static void field(StringBuilder j, String k, Object v) {
    field(j, k, v, "  ");
  }

  private static void field(StringBuilder j, String k, Object v, String indent) {
    j.append(indent).append(quote(k)).append(": ");
    if (v instanceof Number) j.append(v);
    else j.append(quote(String.valueOf(v)));
    j.append(",\n");
  }

  /** JSON string literal; like {@link JSONObject#quote} but leaves '/' alone so paths stay readable. */
  static String quote(String s) {
    StringBuilder b = new StringBuilder(s.length() + 2).append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"': b.append("\\\""); break;
        case '\\': b.append("\\\\"); break;
        case '\n': b.append("\\n"); break;
        case '\r': b.append("\\r"); break;
        case '\t': b.append("\\t"); break;
        case '\b': b.append("\\b"); break;
        case '\f': b.append("\\f"); break;
        default:
          if (c < 0x20 || (c >= 0x2028 && c <= 0x2029)) b.append(String.format("\\u%04x", (int) c));
          else b.append(c);
      }
    }
    return b.append('"').toString();
  }

  private static void trimComma(StringBuilder j) {
    int i = j.length() - 2;
    if (i >= 0 && j.charAt(i) == ',' && j.charAt(i + 1) == '\n') j.deleteCharAt(i);
  }

  private static String enc(String s) {
    try {
      return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    } catch (UnsupportedEncodingException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String shortSha(String s) {
    return s == null || s.length() < 12 ? String.valueOf(s) : s.substring(0, 12);
  }

  private static String t(String s) {
    return s == null ? "" : s.trim();
  }

  private PackLineage() {}
}
