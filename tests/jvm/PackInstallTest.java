import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/** Installing a validated pack (roadmap steps 4–5). */
public final class PackInstallTest {
  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static PackInstall.Provenance prov(String manifest) {
    return new PackInstall.Provenance(
        Packs.parseRepo("Victorious93/victorbots-packs"),
        "0123456789abcdef0123456789abcdef01234567",
        Packs.sha256(manifest));
  }

  public static void main(String[] a) throws Exception {
    String manifest = read("docs/examples/pack-example/pack.json");
    Fakes.Env e = Fakes.env();
    PackInstall.Result r = PackInstall.apply(e.db, manifest, prov(manifest), "0.2.0");
    T.check("install id assigned", r.installId > 0);
    T.eq("one bot installed", 1, r.botIds.size());
    long bot = r.botIds.get(0);
    JSONObject row = e.db.one("SELECT * FROM bots WHERE id=?", bot);
    T.eq("installed name", "QA Auditor", row.optString("name"));
    T.eq("installed symbol", "◎", row.optString("avatar"));
    T.check("new uid (not from the pack)", row.optString("uid").length() >= 16);
    T.eq("no policy from the pack", "", row.optString("policy"));
    T.eq("no model from the pack", "", row.optString("model"));
    T.check("no provider profile from the pack", row.optString("profile", "").isEmpty());
    T.eq("pack bot id recorded", "qa-auditor", row.optString("pack_bot_id"));
    T.eq("unmodified", 0L, row.optLong("pack_modified"));
    T.eq("pack_install set", r.installId, row.optLong("pack_install"));
    T.eq("instructions kept", new JSONObject(manifest).getJSONArray("bots").getJSONObject(0).getString("instructions"), row.optString("instructions"));

    CommsBots.Config cfg = new CommsBots(e.db).get(bot);
    T.eq("communications start in Approval", CommsBots.Mode.APPROVAL, cfg.mode);

    // Existing bot named QA Auditor is not overwritten; a second install gets a distinct name and uid.
    PackInstall.Result r2 = PackInstall.apply(e.db, manifest, prov(manifest), "0.2.0");
    JSONObject row2 = e.db.one("SELECT * FROM bots WHERE id=?", r2.botIds.get(0));
    T.eq("name conflict suffix", "QA Auditor (pack)", row2.optString("name"));
    T.check("second uid differs", !row.optString("uid").equals(row2.optString("uid")));

    T.throwsIae("wrong digest refused", () -> {
      PackInstall.Provenance bad = new PackInstall.Provenance(
          Packs.parseRepo("Victorious93/victorbots-packs"),
          "0123456789abcdef0123456789abcdef01234567",
          "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
      PackInstall.apply(e.db, manifest, bad, "0.2.0");
    });
    T.throwsIae("old app refused", () -> PackInstall.apply(e.db, manifest, prov(manifest), "0.1.0"));
    T.throwsIae("policy field refused at apply", () -> {
      String hostile = manifest.replace("\"schemaVersion\": 1", "\"schemaVersion\": 1, \"policy\": \"allow_cloud\"");
      PackInstall.apply(e.db, hostile, prov(hostile), "0.2.0");
    });

    String withTpl = manifest.replace(
        "\"bots\"",
        "\"routineTemplates\": [{\"id\":\"morning-brief\",\"title\":\"Morning brief\",\"blurb\":\"A short daily briefing at 08:00.\",\"target\":\"PHONE\",\"instruction\":\"Write a short morning brief. Do not invent events.\",\"schedule\":{\"type\":\"daily\",\"time\":\"08:00\"}}], \"bots\"");
    PackInstall.Result r3 = PackInstall.apply(e.db, withTpl, prov(withTpl), "0.2.0");
    T.eq("templates are not auto-created", 0L, e.db.count("SELECT COUNT(*) n FROM routines WHERE pack_install=?", r3.installId));
    long rid = PackInstall.applyTemplate(e.db, r3.installId, "morning-brief", r3.botIds.get(0), "UTC");
    JSONObject routine = e.db.one("SELECT * FROM routines WHERE id=?", rid);
    T.eq("applied routine starts off", 0L, routine.optLong("enabled"));
    T.eq("applied routine has no tool", "", routine.optString("tool"));
    T.eq("template id recorded", "morning-brief", routine.optString("pack_template_id"));
    T.throwsIae("unknown template refused", () -> PackInstall.applyTemplate(e.db, r3.installId, "no-such", r3.botIds.get(0), "UTC"));

    String withStyle = manifest.replace(
        "\"bots\"",
        "\"styleProfiles\": [{\"name\":\"Pack Voice\",\"scope\":\"global\",\"examples\":[\"Thanks, that helps.\"]}], \"bots\"");
    PackInstall.Result r4 = PackInstall.apply(e.db, withStyle, prov(withStyle), "0.2.0");
    T.eq("style imported", 1, r4.styleIds.size());
    T.eq("style has no contacts", 0, new StyleProfiles(e.db).get(r4.styleIds.get(0)).optString("contacts", "[]").replace(" ", "").equals("[]") ? 0 : 1);
    // The check above is a bit awkward if contacts is "[]"; also verify name:
    T.eq("style name stored", "Pack Voice", new StyleProfiles(e.db).get(r4.styleIds.get(0)).optString("name"));

    PackInstall.markModified(e.db, r2.botIds.get(0));
    T.eq("edited pack bot is marked modified", 1L, e.db.one("SELECT pack_modified p FROM bots WHERE id=?", r2.botIds.get(0)).optLong("p"));

    // Uninstall leaves chats: give the first installed bot a chat, then uninstall.
    e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", bot, "Kept", 1L, "kept-chat");
    PackInstall.uninstall(e.db, r.installId, false);
    T.check("bot with a chat was kept", e.db.one("SELECT id FROM bots WHERE id=?", bot) != null);
    T.eq("kept bot detached from pack", 0L, e.db.one("SELECT pack_install p FROM bots WHERE id=?", bot).optLong("p"));
    T.check("chat still there", e.db.one("SELECT id FROM chats WHERE uid=?", "kept-chat") != null);

    PackInstall.uninstall(e.db, r2.installId, false);
    T.check("modified bot was kept", e.db.one("SELECT id FROM bots WHERE id=?", r2.botIds.get(0)) != null);
    PackInstall.uninstall(e.db, r4.installId, false);
    T.check("unmodified bot without chats was removed", e.db.one("SELECT id FROM bots WHERE id=?", r4.botIds.get(0)) == null);

    // Source guards.
    String src = read("app/src/main/java/com/victorious/bots/PackInstall.java");
    T.check("PackInstall has no android imports", !src.contains("import android."));
    T.check("PackInstall does not call Provider.chat", !src.contains("Provider.chat"));
    T.check("PackInstall does not write a key", !src.contains("secrets.save") && !src.contains("SecretStore"));

    String more = read("app/src/main/java/com/victorious/bots/MoreScreens.java");
    T.check("More menu includes Bot packs", more.contains("\"packs\", \"Bot packs\""));
    T.check("More dispatches packs to PackScreens", more.contains("packs.render(body)"));
    String uiSrc = read("app/src/main/java/com/victorious/bots/PackScreens.java");
    T.check("PackScreens uses Ui neon colours only", uiSrc.contains("Ui.ACCENT") && !uiSrc.contains("Color.WHITE") && !uiSrc.contains("0xffffffff") && !uiSrc.contains("0xFFFFFFFF"));
    T.check("PackScreens installs only after confirm", uiSrc.contains("Install") && uiSrc.contains("review.text()"));
    T.check("PackScreens does not store a GitHub token", uiSrc.contains("No GitHub token is stored") && !uiSrc.contains("Authorization") && !uiSrc.contains("VB_GH_PAT"));
    T.check("PackScreens does not call Provider.chat", !uiSrc.contains("Provider.chat"));
    T.check("PackScreens mentions Approval mode", uiSrc.contains("Approval"));
    T.check("PackScreens English store wording", uiSrc.contains("Official store") && uiSrc.contains("Install from a GitHub repository"));

    T.done();
  }

  private PackInstallTest() {}
}
