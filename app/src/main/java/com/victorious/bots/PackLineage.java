package com.victorious.bots;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
          "INSERT INTO bots(name,description,instructions,avatar,image,uid,profile,model,policy,project,reasoning,role_hint,pack_install,pack_bot_id,pack_modified,lineage,sampling) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,0,?,0,?,?)",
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
          lineage,
          ModelSettings.fromJson(b.optString("sampling")).toJson()));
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

  /**
   * Checks the bots chosen for publishing: 1 to {@link Packs#MAX_BOTS}, all still there.
   * Returns the ids in the given order; throws a message the owner can read.
   */
  public static List<Long> checkSelection(Db db, List<Long> botIds) {
    if (botIds == null || botIds.isEmpty()) throw new IllegalArgumentException("Choose at least one bot.");
    List<Long> out = new ArrayList<>();
    for (Long id : botIds) if (id != null) out.add(id);
    if (out.isEmpty()) throw new IllegalArgumentException("Choose at least one bot.");
    if (out.size() > Packs.MAX_BOTS)
      throw new IllegalArgumentException("A pack holds at most " + Packs.MAX_BOTS + " bots. You chose " + out.size() + ".");
    Set<String> names = new LinkedHashSet<>();
    for (long id : out) {
      JSONObject b = db.one("SELECT name FROM bots WHERE id=?", id);
      if (b == null) throw new IllegalArgumentException("A chosen bot no longer exists.");
      if (!names.add(t(b.optString("name")).toLowerCase(Locale.ROOT)))
        throw new IllegalArgumentException("Two chosen bots are both called “" + t(b.optString("name")) + "”. Rename one first; names in a pack must differ.");
    }
    return out;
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
    String name = first.optString("name");
    if (botIds.size() > 1) {
      // Several bots: keep the pack of an installed lineage only when they all come from the same one.
      boolean same = l != null && l.hasPack() && KIND_INSTALLED.equals(l.kind);
      for (Long other : botIds) {
        Lineage o = of(db, other);
        if (o == null || !o.hasPack() || !KIND_INSTALLED.equals(o.kind) || !o.packId.equals(l == null ? "" : l.packId)) same = false;
      }
      if (!same) {
        id = "my-bot-pack";
        version = "1.0.0";
        name = "My bot pack";
        desc = "A pack of " + botIds.size() + " VictorBots bots.";
      }
    }
    return new Meta(id, name, desc.length() > 240 ? desc.substring(0, 240) : desc, version, "", "MIT");
  }

  /** What to add to the pack besides the bots' text. Nothing is included unless chosen. */
  public static final class Options {
    /** True: every chosen bot's avatar image is included (when it has one that fits). */
    public final boolean avatars;
    /** Bots whose avatar image is included even when {@link #avatars} is false (per-bot ticks). */
    public final Set<Long> avatarBotIds = new LinkedHashSet<>();
    public final Set<Long> routineIds, styleIds;

    public Options(boolean avatars, Set<Long> routineIds, Set<Long> styleIds) {
      this.avatars = avatars;
      this.routineIds = routineIds == null ? new LinkedHashSet<Long>() : new LinkedHashSet<>(routineIds);
      this.styleIds = styleIds == null ? new LinkedHashSet<Long>() : new LinkedHashSet<>(styleIds);
    }

    public static Options none() {
      return new Options(false, null, null);
    }

    /** Per-bot avatar ticks: only the listed bots get their image in the pack. */
    public static Options perBot(Set<Long> avatarBotIds, Set<Long> routineIds, Set<Long> styleIds) {
      Options o = new Options(false, routineIds, styleIds);
      if (avatarBotIds != null) o.avatarBotIds.addAll(avatarBotIds);
      return o;
    }

    boolean wantsAvatar(long botId) {
      return avatars || avatarBotIds.contains(botId);
    }
  }

  /** One routine or writing style the owner may tick for publishing. */
  public static final class Candidate {
    public final long id;
    public final String label;
    /** Null when it can be exported; otherwise why it cannot (shown, never exported). */
    public final String problem;

    Candidate(long id, String label, String problem) {
      this.id = id;
      this.label = label;
      this.problem = problem;
    }

    public boolean exportable() {
      return problem == null;
    }
  }

  /** What could be added for one bot. */
  public static final class Candidates {
    public final boolean hasAvatar;
    public final String avatarProblem;
    public final List<Candidate> routines = new ArrayList<>();
    public final List<Candidate> styles = new ArrayList<>();

    Candidates(boolean hasAvatar, String avatarProblem) {
      this.hasAvatar = hasAvatar;
      this.avatarProblem = avatarProblem;
    }
  }

  /** The result of an export: pack.json, any avatar files, and notes about what was left out. */
  public static final class Bundle {
    public final String packJson;
    /** File name (next to pack.json) to PNG bytes. Empty without avatars. */
    public final Map<String, byte[]> files;
    public final List<String> notes;
    public final int routines, styles;

    Bundle(String packJson, Map<String, byte[]> files, List<String> notes, int routines, int styles) {
      this.packJson = packJson;
      this.files = files;
      this.notes = notes;
      this.routines = routines;
      this.styles = styles;
    }

    /** Names the pack folder holds: pack.json then the avatars. */
    public List<String> fileNames() {
      List<String> n = new ArrayList<>();
      n.add("pack.json");
      n.addAll(files.keySet());
      return n;
    }
  }

  /** The routines and writing styles attached to a bot, and whether its avatar image can be published. */
  public static Candidates candidates(Db db, long botId, PackAvatar.Source images) {
    JSONObject b = db.one("SELECT uid,image FROM bots WHERE id=?", botId);
    if (b == null) throw new IllegalArgumentException("That bot no longer exists.");
    String image = b.optString("image");
    boolean has = !image.isEmpty();
    String why = null;
    if (has) why = avatarProblem(images, image, null);
    Candidates c = new Candidates(has, why);
    for (JSONObject r : db.rows("SELECT id,name,target,tool,instruction,schedule FROM routines WHERE bot=? ORDER BY id", botId)) {
      String label = t(r.optString("name")) + " (" + r.optString("target") + ", " + safeSchedule(r.optString("schedule")) + ")";
      c.routines.add(new Candidate(r.optLong("id"), label, routineProblem(r)));
    }
    for (JSONObject p : styleRows(db, botId, b.optString("uid"))) {
      c.styles.add(new Candidate(p.optLong("id"), t(p.optString("name")), styleProblem(p)));
    }
    return c;
  }

  /**
   * Builds a schemaVersion 1 {@code pack.json} from local bots, bots only. Only safe bot fields are
   * written; no provider, model, policy, project, connectors or memories. See
   * {@link #exportBundle} for avatars, routine templates and writing styles.
   */
  public static String export(Db db, List<Long> botIds, Meta meta) {
    return exportBundle(db, botIds, meta, Options.none(), null).packJson;
  }

  /**
   * Builds the pack for the chosen bots plus whatever {@code opts} adds. Avatars are PNGs (at most
   * 256 KB and 512 px, shrunk by {@code images}) with their SHA-256 in the manifest. Routines become
   * templates only: title, blurb, PHONE target, instruction and a daily or weekly time. They carry no
   * enabled state, time zone, next run, arguments, tool or other id, so installing one never switches
   * anything on. Writing styles carry only a name, the global scope and acceptable examples. The
   * result is re-validated with {@link Packs#parseManifest} and {@link Packs#verifyBytes} against an
   * index entry, refused if any text looks like a credential or links to a program or archive.
   */
  public static Bundle exportBundle(Db db, List<Long> botIds, Meta meta, Options opts, PackAvatar.Source images) {
    botIds = checkSelection(db, botIds);
    if (meta == null) throw new IllegalArgumentException("Fill in the pack details.");
    if (meta.author.isEmpty()) throw new IllegalArgumentException("Enter an author name (yours or a GitHub user name).");
    if (opts == null) opts = Options.none();
    List<String> notes = new ArrayList<>();
    Map<String, byte[]> files = new LinkedHashMap<>();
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
    List<String> botUids = new ArrayList<>();
    List<Long> botRowIds = new ArrayList<>();
    for (long id : botIds) {
      JSONObject b = db.one("SELECT * FROM bots WHERE id=?", id);
      if (b == null) throw new IllegalArgumentException("A chosen bot no longer exists.");
      Lineage l = of(db, id);
      if (parent == null && l != null && l.hasPack()) parent = l;
      String bid = l != null && Packs.isSlug(l.packBotId) && KIND_INSTALLED.equals(l.kind) ? l.packBotId : suggestId(b.optString("name"));
      String base = bid;
      for (int n = 2; !ids.add(bid); n++) bid = trimId(base, "-" + n);
      botUids.add(b.optString("uid"));
      botRowIds.add(id);
      StringBuilder o = new StringBuilder("    {\n");
      field(o, "id", bid, "      ");
      field(o, "name", t(b.optString("name")), "      ");
      if (!t(b.optString("description")).isEmpty()) field(o, "description", t(b.optString("description")), "      ");
      field(o, "instructions", t(b.optString("instructions")), "      ");
      if (!t(b.optString("avatar")).isEmpty()) field(o, "symbol", t(b.optString("avatar")), "      ");
      if (!t(b.optString("role_hint")).isEmpty()) field(o, "roleHint", t(b.optString("role_hint")), "      ");
      if (opts.wantsAvatar(id) && !b.optString("image").isEmpty()) {
        byte[][] out = new byte[1][];
        String why = avatarProblem(images, b.optString("image"), out);
        if (why != null) notes.add("The avatar image of " + t(b.optString("name")) + " was left out: " + why + ". Its symbol is still included.");
        else {
          String file = bid + ".png";
          files.put(file, out[0]);
          o.append("      \"avatar\": { \"file\": ").append(quote(file)).append(", \"sha256\": ").append(quote(Packs.sha256(out[0]))).append(" },\n");
        }
      }
      trimComma(o);
      o.append("    }");
      bots.add(o.toString());
    }
    j.append("  \"bots\": [\n");
    for (int i = 0; i < bots.size(); i++) j.append(bots.get(i)).append(i + 1 < bots.size() ? ",\n" : "\n");
    j.append("  ],\n");

    // Routine templates: templates only, off until applied, no schedule state or credentials.
    List<String> templates = new ArrayList<>();
    Set<String> tids = new LinkedHashSet<>();
    for (long rid : opts.routineIds) {
      JSONObject r = db.one("SELECT id,bot,name,target,tool,instruction,schedule FROM routines WHERE id=?", rid);
      if (r == null || !botRowIds.contains(r.optLong("bot"))) {
        notes.add("A chosen routine does not belong to these bots and was left out.");
        continue;
      }
      String why = routineProblem(r);
      if (why != null) {
        notes.add("The routine “" + t(r.optString("name")) + "” was left out: " + why + ".");
        continue;
      }
      if (templates.size() >= Packs.MAX_TEMPLATES) {
        notes.add("A pack holds at most " + Packs.MAX_TEMPLATES + " routine templates; “" + t(r.optString("name")) + "” was left out.");
        continue;
      }
      String tid = suggestId(r.optString("name"));
      String tbase = tid;
      for (int n = 2; !tids.add(tid); n++) tid = trimId(tbase, "-" + n);
      JSONObject sch = scheduleOf(r.optString("schedule"));
      StringBuilder o = new StringBuilder("    {\n");
      field(o, "id", tid, "      ");
      field(o, "title", t(r.optString("name")), "      ");
      String blurb = "A " + describeSchedule(sch) + " routine template.";
      field(o, "blurb", blurb, "      ");
      field(o, "target", "PHONE", "      ");
      field(o, "instruction", t(r.optString("instruction")), "      ");
      o.append("      \"schedule\": { \"type\": ").append(quote(sch.optString("type"))).append(", \"time\": ").append(quote(sch.optString("time")));
      if ("weekly".equals(sch.optString("type"))) o.append(", \"days\": ").append(daysJson(sch.optJSONArray("days")));
      o.append(" }\n    }");
      templates.add(o.toString());
    }
    if (!templates.isEmpty()) {
      j.append("  \"routineTemplates\": [\n");
      for (int i = 0; i < templates.size(); i++) j.append(templates.get(i)).append(i + 1 < templates.size() ? ",\n" : "\n");
      j.append("  ],\n");
    }

    // Writing styles: name, global scope and acceptable examples only.
    List<String> styles = new ArrayList<>();
    if (!opts.styleIds.isEmpty()) {
      StyleProfiles sp = new StyleProfiles(db);
      for (long sid : opts.styleIds) {
        JSONObject p = db.one("SELECT id,uid,name,scope,bot_uid FROM style_profiles WHERE id=?", sid);
        boolean mine = false;
        if (p != null) {
          for (int i = 0; i < botRowIds.size(); i++) {
            for (JSONObject q : styleRows(db, botRowIds.get(i), botUids.get(i))) if (q.optLong("id") == sid) mine = true;
          }
        }
        if (p == null || !mine) {
          notes.add("A chosen writing style does not belong to these bots and was left out.");
          continue;
        }
        String why = styleProblem(p);
        if (why != null) {
          notes.add("The writing style “" + t(p.optString("name")) + "” was left out: " + why + ".");
          continue;
        }
        if (styles.size() >= Packs.MAX_STYLES) {
          notes.add("A pack holds at most " + Packs.MAX_STYLES + " writing styles; “" + t(p.optString("name")) + "” was left out.");
          continue;
        }
        List<String> ex = new ArrayList<>();
        int dropped = 0;
        for (JSONObject e : sp.examples(sid)) {
          String text = t(e.optString("text"));
          if (text.length() >= 2 && text.length() <= 300 && StyleProfiles.acceptable(text) && ex.size() < 50 && !ex.contains(text)) ex.add(text);
          else dropped++;
        }
        if (dropped > 0) notes.add(dropped + " example" + (dropped == 1 ? "" : "s") + " of the style “" + t(p.optString("name")) + "” did not meet the pack rules and " + (dropped == 1 ? "was" : "were") + " left out.");
        StringBuilder o = new StringBuilder("    {\n");
        field(o, "name", t(p.optString("name")), "      ");
        field(o, "scope", "global", "      ");
        o.append("      \"examples\": [");
        for (int i = 0; i < ex.size(); i++) o.append(i == 0 ? "\n        " : ",\n        ").append(quote(ex.get(i)));
        o.append(ex.isEmpty() ? "]\n    }" : "\n      ]\n    }");
        styles.add(o.toString());
      }
    }
    if (!styles.isEmpty()) {
      j.append("  \"styleProfiles\": [\n");
      for (int i = 0; i < styles.size(); i++) j.append(styles.get(i)).append(i + 1 < styles.size() ? ",\n" : "\n");
      j.append("  ],\n");
    }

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
        throw new IllegalArgumentException("Some text in the pack looks like it contains a key or token. Remove it before publishing.");
    if (EXEC_URL.matcher(text).find())
      throw new IllegalArgumentException("Some text in the pack links to a program or archive. Packs cannot include those links.");
    Packs.Errors err = Packs.errors();
    Packs.Pack parsed = Packs.parseManifest(text, err);
    if (parsed == null || !err.ok())
      throw new IllegalArgumentException(err.errors.isEmpty() ? "The exported pack is not valid." : err.errors.get(0));
    // Round trip: the index entry a maintainer would add must verify against these exact bytes.
    Packs.Errors ierr = Packs.errors();
    Packs.Index idx = Packs.parseIndex("{\"schemaVersion\":1,\"packs\":[" + indexEntry(text, files) + "]}", ierr);
    if (idx == null || idx.get(parsed.id) == null || !ierr.ok())
      throw new IllegalArgumentException(ierr.errors.isEmpty() ? "The index entry is not valid." : ierr.errors.get(0));
    Packs.verifyBytes(parsed, text.getBytes(java.nio.charset.StandardCharsets.UTF_8), files, idx.get(parsed.id), ierr);
    if (!ierr.ok()) throw new IllegalArgumentException(ierr.errors.get(0));
    return new Bundle(text, java.util.Collections.unmodifiableMap(files), notes, parsed.routineTemplates.size(), parsed.styleProfiles.size());
  }

  // ---- what may be exported

  private static String avatarProblem(PackAvatar.Source images, String storedName, byte[][] out) {
    if (images == null) return "avatar images are not available here";
    if (!PackAvatar.isStoredName(storedName)) return "its image file name is not recognised";
    try {
      byte[] png = images.pngFor(storedName);
      if (png == null) return "the image could not be read";
      String why = PackAvatar.problemRaw(png);
      if (why != null) return why;
      if (out != null) out[0] = png;
      return null;
    } catch (Exception e) {
      return "the image could not be read";
    }
  }

  /** Why this routine cannot be a pack template, or null. Only phone, tool-free, daily or weekly routines can. */
  static String routineProblem(JSONObject r) {
    if (!"PHONE".equals(r.optString("target"))) return "only phone routines can be pack templates";
    if (!t(r.optString("tool")).isEmpty()) return "it runs a tool, and packs cannot carry tool calls";
    String name = t(r.optString("name"));
    if (name.isEmpty() || name.length() > 80) return "its name must be 1 to 80 characters";
    String ins = t(r.optString("instruction"));
    if (ins.isEmpty() || ins.length() > 4000) return "its instruction must be 1 to 4000 characters";
    JSONObject s = scheduleOf(r.optString("schedule"));
    if (s == null) return "only daily or weekly schedules can be pack templates";
    return null;
  }

  /** Daily or weekly schedule reduced to type, time and days, or null. Everything else is dropped. */
  static JSONObject scheduleOf(String raw) {
    try {
      JSONObject s = new JSONObject(raw);
      String type = s.optString("type");
      String time = s.optString("time");
      if (!time.matches("([01]\\d|2[0-3]):[0-5]\\d")) return null;
      JSONObject o = new JSONObject().put("type", type).put("time", time);
      if ("daily".equals(type)) return o;
      if (!"weekly".equals(type)) return null;
      org.json.JSONArray d = s.optJSONArray("days");
      if (d == null || d.length() == 0 || d.length() > 7) return null;
      Set<Integer> seen = new LinkedHashSet<>();
      for (int i = 0; i < d.length(); i++) {
        int v = d.optInt(i, -1);
        if (v < 0 || v > 6 || !seen.add(v)) return null;
      }
      return o.put("days", new org.json.JSONArray(seen));
    } catch (JSONException e) {
      return null;
    }
  }

  private static String safeSchedule(String raw) {
    JSONObject s = scheduleOf(raw);
    return s == null ? "not a daily or weekly schedule" : describeSchedule(s);
  }

  private static String describeSchedule(JSONObject s) {
    if ("daily".equals(s.optString("type"))) return "daily at " + s.optString("time");
    String[] names = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
    StringBuilder d = new StringBuilder();
    org.json.JSONArray a = s.optJSONArray("days");
    for (int i = 0; a != null && i < a.length(); i++) d.append(d.length() == 0 ? "" : ", ").append(names[a.optInt(i)]);
    return "weekly on " + d + " at " + s.optString("time");
  }

  private static String daysJson(org.json.JSONArray a) {
    StringBuilder d = new StringBuilder("[");
    for (int i = 0; a != null && i < a.length(); i++) d.append(i == 0 ? "" : ", ").append(a.optInt(i));
    return d.append("]").toString();
  }

  /** Style profiles attached to this bot: its own, or the one its communications setting uses. */
  private static List<JSONObject> styleRows(Db db, long botId, String botUid) {
    List<JSONObject> out = new ArrayList<>();
    Set<Long> seen = new LinkedHashSet<>();
    String uid = botUid == null ? "" : botUid;
    if (!uid.isEmpty())
      for (JSONObject p : db.rows("SELECT id,uid,name,scope,bot_uid FROM style_profiles WHERE bot_uid=? ORDER BY id", uid))
        if (seen.add(p.optLong("id"))) out.add(p);
    JSONObject c = db.one("SELECT profile_uid FROM comm_bots WHERE bot=?", botId);
    if (c != null && !c.optString("profile_uid").isEmpty()) {
      JSONObject p = db.one("SELECT id,uid,name,scope,bot_uid FROM style_profiles WHERE uid=?", c.optString("profile_uid"));
      if (p != null && seen.add(p.optLong("id"))) out.add(p);
    }
    return out;
  }

  /** Why this style cannot be in a pack, or null. Contacts are never exported, and only the global scope is allowed. */
  static String styleProblem(JSONObject p) {
    if (!"global".equals(p.optString("scope"))) return "only global writing styles can be pack content (this one is for " + p.optString("scope") + "s)";
    String name = t(p.optString("name"));
    if (name.isEmpty() || name.length() > 80) return "its name must be 1 to 80 characters";
    return null;
  }

  /** The index.json entry a maintainer adds for this exact pack.json text (no extra files). */
  public static String indexEntry(String packJson) {
    return indexEntry(packJson, null);
  }

  /** As above, listing each avatar file with its SHA-256. */
  public static String indexEntry(String packJson, Map<String, byte[]> files) {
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
    j.append("  \"files\": [ { \"path\": \"pack.json\", \"sha256\": \"").append(sha).append("\" }");
    if (files != null)
      for (Map.Entry<String, byte[]> f : files.entrySet())
        j.append(", { \"path\": ").append(quote(f.getKey())).append(", \"sha256\": \"").append(Packs.sha256(f.getValue())).append("\" }");
    j.append(" ]\n}");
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

  /** GitHub's upload page for the pack folder, where avatar PNGs are added in the same pull request. */
  public static String uploadUrl(String packId) {
    if (!Packs.isSlug(packId)) throw new IllegalArgumentException("The pack id must be kebab-case.");
    return "https://github.com/" + Packs.STORE_OWNER + "/" + Packs.STORE_REPO + "/upload/main/packs/" + packId;
  }

  /** Step-by-step text shown with the Publish buttons. */
  public static String steps(String packId, boolean prefilled) {
    return steps(packId, prefilled, null);
  }

  /** As above; with avatar files it adds the save-and-upload steps (the browser cannot prefill a PNG). */
  public static String steps(String packId, boolean prefilled, List<String> avatarFiles) {
    boolean img = avatarFiles != null && !avatarFiles.isEmpty();
    StringBuilder b = new StringBuilder();
    b.append("1. Tap Copy pack.json.\n");
    b.append("2. Tap Open GitHub. Sign in there if asked. If you cannot write to " + Packs.STORE_OWNER + "/" + Packs.STORE_REPO
        + ", GitHub offers to fork it for you; accept.\n");
    b.append("3. The new file is packs/" + packId + "/pack.json. "
        + (prefilled ? "Its text is already filled in; check it matches." : "Paste the copied text into the file.") + "\n");
    b.append("4. Tap Commit changes (or Propose changes). Do not open the pull request yet if you have images to add.\n");
    int n = 5;
    if (img) {
      b.append(n++ + ". Tap Save for each image (" + String.join(", ", avatarFiles) + ") and keep the file name. Then tap Open the GitHub upload page, drop the saved PNGs into packs/" + packId + "/ on the same branch, and commit.\n");
    }
    b.append(n++ + ". Create the pull request.\n");
    b.append(n + ". In the pull request, add the index.json entry shown below (or ask a maintainer to). The entry lists every file with its SHA-256. The repository's Validate packs check must pass before it can be merged.\n\n");
    b.append("VictorBots does not send anything to GitHub and stores no GitHub token. Everything happens in your browser.");
    return b.toString();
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
