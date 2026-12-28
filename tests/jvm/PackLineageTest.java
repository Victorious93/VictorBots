import com.victorious.bots.*;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/** Clone, Build-on, edit-counts-as-edited, lineage after uninstall, and Publish-as-PR export. */
public final class PackLineageTest {
  static final String COMMIT = "0123456789abcdef0123456789abcdef01234567";

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static PackInstall.Provenance prov(String manifest) {
    return new PackInstall.Provenance(Packs.parseRepo("Victorious93/victorbots-packs"), COMMIT, Packs.sha256(manifest));
  }

  public static void main(String[] a) throws Exception {
    String manifest = read("docs/examples/pack-example/pack.json");
    String digest = Packs.sha256(manifest);
    Fakes.Env e = Fakes.env();
    PackInstall.Result r = PackInstall.apply(e.db, manifest, prov(manifest), "0.2.0");
    long bot = r.botIds.get(0);
    e.db.update("UPDATE bots SET policy='pc_only',project='secret-project',role_hint='qa' WHERE id=?", bot);
    e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", bot, "Original chat", 1L, "orig-chat");

    // Lineage of an installed pack bot comes from the install.
    PackLineage.Lineage li = PackLineage.of(e.db, bot);
    T.check("installed bot has lineage", li != null);
    T.eq("installed kind", PackLineage.KIND_INSTALLED, li.kind);
    T.eq("lineage pack id", "qa-auditor-starter", li.packId);
    T.eq("lineage version", "1.0.0", li.packVersion);
    T.eq("lineage sha", digest, li.packSha256);
    T.eq("lineage commit", COMMIT, li.commit);
    T.eq("lineage repo", "Victorious93/victorbots-packs", li.repository);
    T.eq("lineage pack bot id", "qa-auditor", li.packBotId);
    T.check("not edited yet", !li.edited);
    T.check("lineage text names the pack", li.describe().contains("qa-auditor-starter 1.0.0"));

    // Clone: independent copy with lineage; nothing private copied.
    long clone = PackLineage.copy(e.db, bot, PackLineage.KIND_CLONE);
    JSONObject c = e.db.one("SELECT * FROM bots WHERE id=?", clone);
    JSONObject o = e.db.one("SELECT * FROM bots WHERE id=?", bot);
    T.check("clone is a new row", clone != bot);
    T.check("clone has a new uid", !c.optString("uid").equals(o.optString("uid")));
    T.eq("clone name", "QA Auditor (copy)", c.optString("name"));
    T.eq("clone keeps instructions", o.optString("instructions"), c.optString("instructions"));
    T.eq("clone keeps symbol", o.optString("avatar"), c.optString("avatar"));
    T.eq("clone keeps role hint", "qa", c.optString("role_hint"));
    T.eq("clone keeps the stricter per-bot policy", "pc_only", c.optString("policy"));
    T.eq("clone does not join the project", "", c.optString("project"));
    T.eq("clone is not part of the install", 0L, c.optLong("pack_install"));
    T.eq("clone starts unedited", 0L, c.optLong("pack_modified"));
    T.eq("clone has no chats", 0L, e.db.count("SELECT COUNT(*) n FROM chats WHERE bot=?", clone));
    PackLineage.Lineage cl = PackLineage.of(e.db, clone);
    T.eq("clone kind", PackLineage.KIND_CLONE, cl.kind);
    T.eq("clone parent pack", "qa-auditor-starter", cl.packId);
    T.eq("clone parent version", "1.0.0", cl.packVersion);
    T.eq("clone parent sha", digest, cl.packSha256);
    T.eq("clone parent commit", COMMIT, cl.commit);
    T.eq("second clone gets a distinct name", "QA Auditor (copy 2)", e.db.one("SELECT name FROM bots WHERE id=?", PackLineage.copy(e.db, bot, PackLineage.KIND_CLONE)).optString("name"));

    // Build-on.
    long built = PackLineage.copy(e.db, bot, PackLineage.KIND_BUILD_ON);
    T.eq("build-on name", "QA Auditor (new)", e.db.one("SELECT name FROM bots WHERE id=?", built).optString("name"));
    T.eq("build-on kind", PackLineage.KIND_BUILD_ON, PackLineage.of(e.db, built).kind);
    T.throwsIae("unknown copy kind refused", () -> PackLineage.copy(e.db, bot, "fork"));
    T.throwsIae("missing bot refused", () -> PackLineage.copy(e.db, 99999, PackLineage.KIND_CLONE));

    // A local bot with no pack has no lineage, and its clone has none either.
    long local = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES(?,?,?,?,?)", "Local Helper", "mine", "Help me.", "★", "local-uid");
    T.check("local bot has no lineage", PackLineage.of(e.db, local) == null);
    T.check("clone of a local bot has no lineage", PackLineage.of(e.db, PackLineage.copy(e.db, local, PackLineage.KIND_CLONE)) == null);

    // Edit counts as edited, and edited bots survive uninstall with lineage.
    PackLineage.edit(e.db, bot, "QA Auditor", "Edited description", o.optString("instructions") + " Also check accessibility.", "◎", "qa");
    T.eq("edit marks the pack bot edited", 1L, e.db.one("SELECT pack_modified p FROM bots WHERE id=?", bot).optLong("p"));
    T.check("lineage reports edited", PackLineage.of(e.db, bot).edited);
    PackLineage.edit(e.db, clone, "QA Auditor (copy)", "x", "Changed.", "◎", "");
    T.throwsIae("edit needs instructions", () -> PackLineage.edit(e.db, clone, "N", "", " ", "", ""));
    T.eq("editing a clone does not attach it to the pack", 0L, e.db.one("SELECT pack_install p FROM bots WHERE id=?", clone).optLong("p"));

    PackInstall.Result r2 = PackInstall.apply(e.db, manifest, prov(manifest), "0.2.0");
    long unchanged = r2.botIds.get(0);
    long fromSecond = PackLineage.copy(e.db, unchanged, PackLineage.KIND_CLONE);
    PackInstall.uninstall(e.db, r2.installId, false);
    T.check("unchanged pack bot removed on uninstall", e.db.one("SELECT id FROM bots WHERE id=?", unchanged) == null);
    T.check("its clone stays after uninstall", e.db.one("SELECT id FROM bots WHERE id=?", fromSecond) != null);
    T.eq("clone keeps lineage after uninstall", "qa-auditor-starter", PackLineage.of(e.db, fromSecond).packId);

    PackInstall.uninstall(e.db, r.installId, false);
    T.check("edited bot kept", e.db.one("SELECT id FROM bots WHERE id=?", bot) != null);
    T.check("its chat kept", e.db.one("SELECT id FROM chats WHERE uid='orig-chat'") != null);
    PackLineage.Lineage kept = PackLineage.of(e.db, bot);
    T.check("kept bot still has lineage", kept != null);
    T.eq("kept lineage kind", PackLineage.KIND_INSTALLED, kept.kind);
    T.eq("kept lineage sha", digest, kept.packSha256);
    T.check("kept lineage still edited", kept.edited);
    T.check("clones survive the original's uninstall", e.db.one("SELECT id FROM bots WHERE id=?", clone) != null);

    // Publish as PR: export a valid pack.json with a parent.
    PackLineage.Meta meta = PackLineage.suggestMeta(e.db, Arrays.asList(bot));
    T.eq("suggested id keeps the pack id for an edited pack bot", "qa-auditor-starter", meta.id);
    T.eq("suggested version bumps minor", "1.1.0", meta.version);
    T.eq("suggested license", "MIT", meta.license);
    T.throwsIae("author required", () -> PackLineage.export(e.db, Arrays.asList(bot), meta));
    PackLineage.Meta m2 = new PackLineage.Meta("qa-auditor-plus", "QA Auditor Plus", "QA with accessibility checks.", "1.0.0", "Victorious", "MIT");
    String json = PackLineage.export(e.db, Arrays.asList(bot, built), m2);
    Packs.Errors err = Packs.errors();
    Packs.Pack p = Packs.parseManifest(json, err);
    T.check("exported pack validates: " + err.errors, p != null && err.ok());
    T.eq("exported id", "qa-auditor-plus", p.id);
    T.eq("exported bots", 2, p.bots.size());
    T.eq("exported bot keeps its pack-local id", "qa-auditor", p.bots.get(0).id);
    T.check("exported edited instructions", p.bots.get(0).instructions.endsWith("Also check accessibility."));
    T.check("exported parent", p.parent != null);
    T.eq("parent id", "qa-auditor-starter", p.parent.id);
    T.eq("parent version", "1.0.0", p.parent.version);
    T.eq("parent commit", COMMIT, p.parent.commit);
    T.eq("parent repository", "Victorious93/victorbots-packs", p.parent.repository);
    JSONObject jo = new JSONObject(json);
    String flat = json.toLowerCase(Locale.ROOT);
    T.check("export has no policy", !flat.contains("\"policy\"") && !flat.contains("pc_only"));
    T.check("export has no project", !flat.contains("secret-project") && !flat.contains("\"project\""));
    T.check("export has no model or profile", !flat.contains("\"model\"") && !flat.contains("\"profile\""));
    T.check("export has no uid", !flat.contains("\"uid\"") && !json.contains(o.optString("uid")));
    T.check("export paths are not slash-escaped", !json.contains("\\/"));
    T.eq("export schemaVersion", 1, jo.getInt("schemaVersion"));
    T.check("export ends with a newline", json.endsWith("}\n"));
    T.throwsIae("more than 8 bots refused", () -> {
      List<Long> many = new ArrayList<>();
      for (int i = 0; i < 9; i++) many.add(local);
      PackLineage.export(e.db, many, m2);
    });
    T.throwsIae("bad license refused", () -> PackLineage.export(e.db, Arrays.asList(local),
        new PackLineage.Meta("x-pack", "X", "d", "1.0.0", "Alex", "MIT; rm -rf")));
    T.throwsIae("bad pack id refused", () -> PackLineage.export(e.db, Arrays.asList(local),
        new PackLineage.Meta("Bad Id", "X", "d", "1.0.0", "Alex", "MIT")));
    long leaky = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES(?,?,?,?,?)", "Leaky", "", "Use key sk-abcdefghijklmnopqrstuvwxyz123456 for calls.", "✦", Ids.uid());
    T.throwsIae("a key in instructions is refused", () -> PackLineage.export(e.db, Arrays.asList(leaky), m2));
    long dl = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES(?,?,?,?,?)", "Downloader", "", "Install https://example.com/tool.apk first.", "✦", Ids.uid());
    T.throwsIae("a link to an executable is refused", () -> PackLineage.export(e.db, Arrays.asList(dl), m2));
    String dup = PackLineage.export(e.db, Arrays.asList(local, PackLineage.copy(e.db, local, PackLineage.KIND_CLONE)),
        new PackLineage.Meta("two-helpers", "Two", "d", "1.0.0", "Alex", "Apache-2.0"));
    T.check("no parent without pack lineage", Packs.parseManifest(dup, Packs.errors()).parent == null);

    // Index entry and GitHub URLs (opened in the browser by the UI; nothing is sent by the app).
    String entry = PackLineage.indexEntry(json);
    T.check("index entry has the exact-bytes digest", entry.contains(Packs.sha256(json)));
    T.check("index entry path", entry.contains("\"path\": \"packs/qa-auditor-plus/\""));
    Packs.Errors ie = Packs.errors();
    Packs.Index idx = Packs.parseIndex("{\"schemaVersion\":1,\"packs\":[" + entry + "]}", ie);
    T.check("index entry parses: " + ie.errors, idx != null && ie.ok());
    Packs.Errors ve = Packs.errors();
    Packs.verifyBytes(p, json.getBytes(StandardCharsets.UTF_8), null, idx.get("qa-auditor-plus"), ve);
    T.check("index entry matches the exported bytes: " + ve.errors, ve.ok());
    String url = PackLineage.newFileUrl("qa-auditor-plus", json);
    T.check("new-file URL is the store repo on github.com", url.startsWith("https://github.com/Victorious93/victorbots-packs/new/main?filename="));
    T.check("new-file URL names the pack path", URLDecoder.decode(url, "UTF-8").contains("filename=packs/qa-auditor-plus/pack.json"));
    T.check("short pack is prefilled", PackLineage.prefilled(url));
    T.eq("prefilled text round-trips", json, URLDecoder.decode(url.substring(url.indexOf("&value=") + 7).replace("+", "%2B"), "UTF-8"));
    StringBuilder longText = new StringBuilder();
    for (int i = 0; i < 230; i++) longText.append("Check every edge case carefully. ");
    long big = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES(?,?,?,?,?)", "Big", "", longText.toString(), "✦", Ids.uid());
    String bigJson = PackLineage.export(e.db, Arrays.asList(big), new PackLineage.Meta("big-pack", "Big", "d", "1.0.0", "Alex", "MIT"));
    String bigUrl = PackLineage.newFileUrl("big-pack", bigJson);
    T.check("long pack is not prefilled", !PackLineage.prefilled(bigUrl) && bigUrl.length() < PackLineage.MAX_PREFILL_URL);
    T.eq("fork URL", "https://github.com/Victorious93/victorbots-packs/fork", PackLineage.forkUrl());
    T.check("steps say no token", PackLineage.steps("x-pack", true).contains("stores no GitHub token"));
    T.check("steps mention paste when not prefilled", PackLineage.steps("x-pack", false).contains("Paste"));
    T.eq("suggestId", "qa-auditor-copy", PackLineage.suggestId("QA Auditor (copy)"));
    T.eq("suggestId digits first", "bot-42-things", PackLineage.suggestId("42 things"));
    T.eq("suggestId empty", "my-bot", PackLineage.suggestId("!!"));

    // Third-party sources get a warning on the review screen; the official store does not.
    T.check("official store recognised", Packs.isOfficial(Packs.parseRepo("victorious93/VictorBots-Packs")));
    T.check("other repos are third-party", !Packs.isOfficial(Packs.parseRepo("someone/victorbots-packs")));

    // Source guards: no network writes or tokens in the publish path.
    String src = read("app/src/main/java/com/victorious/bots/PackLineage.java");
    T.check("PackLineage has no android imports", !src.contains("import android."));
    T.check("PackLineage opens no connections", !src.contains("HttpURLConnection") && !src.contains("openConnection") && !src.contains("PackFetch"));
    T.check("PackLineage stores no token", !src.contains("Authorization") && !src.contains("SecretStore") && !src.contains("secrets."));
    String ui = read("app/src/main/java/com/victorious/bots/PackScreens.java");
    T.check("PackScreens offers Clone, Build on, Edit and Publish", ui.contains("\"Clone\"") && ui.contains("\"Build on\"") && ui.contains("\"Edit\"") && ui.contains("Publish as PR"));
    T.check("PackScreens publish uses the browser, not the network", ui.contains("Intent.ACTION_VIEW") && !ui.contains("Authorization"));
    T.check("PackScreens neon only", !ui.contains("Color.WHITE") && !ui.contains("0xffffffff") && !ui.contains("0xFFFFFFFF"));

    T.done();
  }

  private PackLineageTest() {}
}
