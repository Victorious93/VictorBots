package com.victorious.bots;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/**
 * Applies a already-validated pack after the owner confirms. Pure Java: no network, no Android.
 * Bots inherit the workspace provider and policy, and have no tools granted. Communications use
 * of a new pack bot starts in Approval mode ({@link CommsBots.Config} default).
 */
public final class PackInstall {
  public static final class Provenance {
    public final Packs.Source source;
    public final String commit, sha256;

    public Provenance(Packs.Source source, String commit, String sha256) {
      this.source = source;
      this.commit = Packs.parseCommit(commit);
      if (sha256 == null || !Packs.SHA256.matcher(sha256).matches())
        throw new IllegalArgumentException("A pack SHA-256 is required.");
      this.sha256 = sha256;
    }

    public String repository() {
      return source.slug();
    }
  }

  public static final class Result {
    public final long installId;
    public final List<Long> botIds;
    public final List<Long> styleIds;
    /** Avatars that were not installed, and why. Never empty text. The bots keep their symbol. */
    public final List<String> notes = new ArrayList<>();
    /** Local bot ids whose pack avatar image was stored. */
    public final List<Long> avatarBotIds = new ArrayList<>();

    Result(long installId, List<Long> botIds, List<Long> styleIds) {
      this.installId = installId;
      this.botIds = botIds;
      this.styleIds = styleIds;
    }
  }

  /**
   * Re-validates the manifest, checks the running app version and the digest, then writes the
   * install in one transaction. Does not create or enable routines; call {@link #applyTemplate}
   * after the owner picks a bot and a time zone.
   */
  public static Result apply(Db db, String manifestText, Provenance prov, String appVersion) {
    return apply(db, manifestText, prov, appVersion, null, null);
  }

  /**
   * As above, and also stores each bot's pack avatar. {@code files} maps file name to the bytes
   * fetched from the pinned commit. Every avatar is checked again here (size, PNG signature and
   * header, pixel size, SHA-256 from the manifest). An avatar that fails, or any failure of the
   * store, leaves the bot on its symbol and adds a note to the result; it never fails the install.
   * Avatars are written after the database transaction commits.
   */
  public static Result apply(Db db, String manifestText, Provenance prov, String appVersion,
      java.util.Map<String, byte[]> files, PackAvatar.Store store) {
    if (prov == null) throw new IllegalArgumentException("A source and commit are required.");
    Packs.Errors err = Packs.errors();
    Packs.Pack pack = Packs.parseManifest(manifestText, err);
    if (pack == null) throw new IllegalArgumentException(first(err));
    byte[] bytes = manifestText.getBytes(StandardCharsets.UTF_8);
    if (!Packs.sha256(bytes).equals(prov.sha256))
      throw new IllegalArgumentException("The pack digest does not match the pinned SHA-256.");
    // Avatar problems are notes, not errors: handled per bot below.
    Packs.verifyBytes(pack, bytes, files, null, err, new ArrayList<String>());
    Packs.appNewEnough(pack.minAppVersion, appVersion, err);
    if (!err.ok()) throw new IllegalArgumentException(first(err));
    try {
      Result result = db.tx(() -> write(db, pack, manifestText, prov));
      installAvatars(db, pack, result, files, store);
      return result;
    } catch (Exception e) {
      if (e instanceof IllegalArgumentException) throw (IllegalArgumentException) e;
      if (e instanceof RuntimeException) throw (RuntimeException) e;
      throw new IllegalArgumentException(e.getMessage() == null ? "Could not install the pack." : e.getMessage());
    }
  }

  private static void installAvatars(Db db, Packs.Pack pack, Result result, java.util.Map<String, byte[]> files, PackAvatar.Store store) {
    for (int i = 0; i < pack.bots.size() && i < result.botIds.size(); i++) {
      Packs.Bot b = pack.bots.get(i);
      if (b.avatar == null) continue;
      long id = result.botIds.get(i);
      String why;
      byte[] body = files == null ? null : files.get(b.avatar.file);
      if (store == null) why = "avatar images are not available here";
      else if (files == null) why = "the image was not downloaded";
      else why = PackAvatar.problem(b.avatar, body);
      if (why == null) {
        try {
          String name = store.save(id, body);
          if (name == null || name.isEmpty() || name.contains("/") || name.contains("..")) throw new IllegalStateException("bad stored name");
          db.update("UPDATE bots SET image=? WHERE id=?", name, id);
          result.avatarBotIds.add(id);
          continue;
        } catch (Exception e) {
          why = "the image could not be saved";
        }
      }
      result.notes.add("The avatar for " + b.name + " was not installed: " + why + ". It uses its symbol instead.");
    }
  }

  private static Result write(Db db, Packs.Pack pack, String manifestText, Provenance prov) throws Exception {
    long now = System.currentTimeMillis();
    long installId = db.insert(
        "INSERT INTO pack_installs(pack_id,pack_version,repository,commit_sha,sha256,manifest,installed) VALUES(?,?,?,?,?,?,?)",
        pack.id, pack.version, prov.repository(), prov.commit, prov.sha256, manifestText, now);
    List<Long> botIds = new ArrayList<>();
    for (Packs.Bot b : pack.bots) {
      String name = uniqueName(db, b.name);
      String symbol = b.symbol == null || b.symbol.trim().isEmpty() ? "✦" : b.symbol;
      long id = db.insert(
          "INSERT INTO bots(name,description,instructions,avatar,image,uid,model,policy,project,reasoning,role_hint,pack_install,pack_bot_id,pack_modified) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,0)",
          name,
          b.description == null ? "" : b.description,
          b.instructions,
          symbol,
          "",
          Ids.uid(),
          "",
          "",
          "",
          "",
          b.roleHint == null ? "" : b.roleHint,
          installId,
          b.id);
      botIds.add(id);
    }
    List<Long> styleIds = new ArrayList<>();
    if (!pack.styleProfiles.isEmpty()) {
      StyleProfiles sp = new StyleProfiles(db);
      for (Packs.Style s : pack.styleProfiles) {
        long sid = sp.create(s.name, "global", new ArrayList<String>(), "");
        for (String ex : s.examples) sp.addExample(sid, ex, "pack");
        styleIds.add(sid);
      }
    }
    return new Result(installId, botIds, styleIds);
  }

  /** Creates a routine from an installed pack template. Always switched off. Phone templates only in v1. */
  public static long applyTemplate(Db db, long installId, String templateId, long botId, String tz) {
    Packs.Pack pack = installedPack(db, installId);
    Packs.Template found = null;
    for (Packs.Template t : pack.routineTemplates) if (t.id.equals(templateId)) found = t;
    if (found == null) throw new IllegalArgumentException("That template is not in this pack.");
    if (!"PHONE".equals(found.target))
      throw new IllegalArgumentException("This pack template can only create a phone routine.");
    if (botId <= 0) throw new IllegalArgumentException("Choose a bot for this routine.");
    JSONObject bot = db.one("SELECT id FROM bots WHERE id=?", botId);
    if (bot == null) throw new IllegalArgumentException("Choose a bot for this routine.");
    long rid = Routines.create(db, found.title, botId, "PHONE", 0, found.instruction, "", "{}", tz, found.scheduleJson, "skip", "skip");
    db.update("UPDATE routines SET pack_install=?,pack_template_id=? WHERE id=?", installId, found.id, rid);
    return rid;
  }

  /**
   * Removes this install's provenance. Unmodified pack bots with no chats are deleted. Modified
   * bots, and any bot that still has a chat, are left unless {@code deleteBotsWithChats} is true
   * (chats then cascade). Edited or enabled pack routines are left; unused off routines are removed.
   * Style profiles are left in place.
   */
  public static void uninstall(Db db, long installId, boolean deleteBotsWithChats) {
    uninstall(db, installId, deleteBotsWithChats, null);
  }

  /** As above; also removes the stored avatar image of each bot that is deleted (never of a bot that stays). */
  public static void uninstall(Db db, long installId, boolean deleteBotsWithChats, PackAvatar.Store store) {
    uninstall(db, installId, deleteBotsWithChats, store, null);
  }

  /** As above; also forgets the per-bot App & task access switches of every bot that is deleted. */
  public static void uninstall(Db db, long installId, boolean deleteBotsWithChats, PackAvatar.Store store, KV kv) {
    final List<String> orphaned = new ArrayList<>();
    final List<Long> candidates = new ArrayList<>();
    JSONObject row = db.one("SELECT id FROM pack_installs WHERE id=?", installId);
    if (row == null) throw new IllegalArgumentException("That pack is not installed.");
    try {
      db.tx(() -> {
        for (JSONObject b : db.rows("SELECT id,pack_modified,image FROM bots WHERE pack_install=?", installId)) {
          long id = b.optLong("id");
          candidates.add(id);
          boolean modified = b.optLong("pack_modified") == 1;
          long chats = db.count("SELECT COUNT(*) n FROM chats WHERE bot=?", id);
          if (modified || (chats > 0 && !deleteBotsWithChats)) {
            PackLineage.keepAfterUninstall(db, id);
            db.update("UPDATE bots SET pack_install=0 WHERE id=?", id);
          } else {
            String img = b.optString("image");
            if (PackAvatar.isStoredName(img)) orphaned.add(img);
            db.update("DELETE FROM bots WHERE id=?", id);
          }
        }
        for (JSONObject r : db.rows("SELECT id,enabled FROM routines WHERE pack_install=?", installId)) {
          long runs = db.count("SELECT COUNT(*) n FROM routine_runs WHERE routine=?", r.optLong("id"));
          if (r.optLong("enabled") == 0 && runs == 0)
            db.update("DELETE FROM routines WHERE id=?", r.optLong("id"));
          else db.update("UPDATE routines SET pack_install=0,pack_template_id='' WHERE id=?", r.optLong("id"));
        }
        db.update("DELETE FROM pack_installs WHERE id=?", installId);
        return null;
      });
      BotAppAccess.forgetMissingBots(db, kv, candidates);
      if (store != null) {
        for (String img : orphaned) {
          try {
            store.delete(img);
          } catch (RuntimeException ignored) {
            // best effort; the bot is already gone
          }
        }
      }
    } catch (Exception e) {
      if (e instanceof IllegalArgumentException) throw (IllegalArgumentException) e;
      if (e instanceof RuntimeException) throw (RuntimeException) e;
      throw new IllegalArgumentException("Could not uninstall the pack.");
    }
  }

  public static Packs.Pack installedPack(Db db, long installId) {
    JSONObject row = db.one("SELECT manifest FROM pack_installs WHERE id=?", installId);
    if (row == null) throw new IllegalArgumentException("That pack is not installed.");
    Packs.Errors err = Packs.errors();
    Packs.Pack pack = Packs.parseManifest(row.optString("manifest"), err);
    if (pack == null) throw new IllegalArgumentException(first(err));
    return pack;
  }

  public static void markModified(Db db, long botId) {
    JSONObject b = db.one("SELECT pack_install FROM bots WHERE id=?", botId);
    if (b != null && b.optLong("pack_install") != 0)
      db.update("UPDATE bots SET pack_modified=1 WHERE id=?", botId);
  }

  private static String uniqueName(Db db, String name) {
    String n = name.trim();
    if (db.count("SELECT COUNT(*) n FROM bots WHERE name=?", n) == 0) return n;
    String suffix = " (pack)";
    String base = n.length() + suffix.length() > 80 ? n.substring(0, Math.max(1, 80 - suffix.length())) : n;
    String candidate = base + suffix;
    int i = 2;
    while (db.count("SELECT COUNT(*) n FROM bots WHERE name=?", candidate) > 0) {
      String numbered = " (pack " + i + ")";
      String b = n.length() + numbered.length() > 80 ? n.substring(0, Math.max(1, 80 - numbered.length())) : n;
      candidate = b + numbered;
      i++;
      if (i > 99) throw new IllegalArgumentException("A bot with this name is already installed.");
    }
    return candidate;
  }

  private static String first(Packs.Errors err) {
    return err.errors.isEmpty() ? "The pack is not valid." : err.errors.get(0);
  }

  private PackInstall() {}
}
