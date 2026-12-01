import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/** Pack format validation (roadmap steps 3–5). */
public final class PacksTest {
  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static byte[] bytes(String p) throws Exception {
    return Files.readAllBytes(Paths.get(p));
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  static Packs.Pack ok(String json) {
    Packs.Errors err = Packs.errors();
    Packs.Pack p = Packs.parseManifest(json, err);
    T.check("parse ok: " + err.errors, err.ok() && p != null);
    return p;
  }

  static void refuse(String name, String json, String needle) {
    Packs.Errors err = Packs.errors();
    Packs.Pack p = Packs.parseManifest(json, err);
    T.check(name + " refused", !err.ok() && p == null);
    boolean hit = false;
    for (String e : err.errors) if (e.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT))) hit = true;
    if (!hit) System.out.println("  errors=" + err.errors);
    T.check(name + " mentions “" + needle + "”", hit);
  }

  public static void main(String[] a) throws Exception {
    String examplePath = "docs/examples/pack-example/pack.json";
    byte[] exampleBytes = bytes(examplePath);
    String example = new String(exampleBytes, StandardCharsets.UTF_8);
    Packs.Errors err = Packs.errors();
    Packs.Pack pack = Packs.parseManifest(example, err);
    T.check("example pack parses", err.ok());
    if (!err.ok()) System.out.println("  " + err.errors);
    T.eq("example pack id", "qa-auditor-starter", pack.id);
    T.eq("example license", "MIT", pack.license);
    T.eq("example version", "1.0.0", pack.version);
    T.eq("example minAppVersion", "0.2.0", pack.minAppVersion);
    T.eq("example bot count", 1, pack.bots.size());
    T.eq("example bot name", "QA Auditor", pack.bots.get(0).name);
    T.eq("example bot symbol", "◎", pack.bots.get(0).symbol);
    T.check("example instructions mention QA Auditor", pack.bots.get(0).instructions.contains("QA Auditor"));
    T.check("example has no templates", pack.routineTemplates.isEmpty());
    T.check("example has no style profiles", pack.styleProfiles.isEmpty());
    T.check("example has no avatar", pack.bots.get(0).avatar == null);
    T.check("current app meets example min version", Packs.appNewEnough(pack.minAppVersion, "0.2.0", Packs.errors()));

    String digest = Packs.sha256(exampleBytes);
    T.check("example sha256 is 64 hex digits", digest.matches("[0-9a-f]{64}"));
    String indexJson =
        "{"
            + "\"schemaVersion\":1,"
            + "\"packs\":[{"
            + "\"id\":\"qa-auditor-starter\","
            + "\"name\":\"QA Auditor (starter)\","
            + "\"version\":\"1.0.0\","
            + "\"description\":\"The built-in QA Auditor starter bot, shipped as a sample pack.\","
            + "\"author\":\"Victorious93\","
            + "\"license\":\"MIT\","
            + "\"minAppVersion\":\"0.2.0\","
            + "\"path\":\"packs/qa-auditor-starter/\","
            + "\"sha256\":\""
            + digest
            + "\","
            + "\"files\":[{\"path\":\"pack.json\",\"sha256\":\""
            + digest
            + "\"}]}]}";
    Packs.Errors ixErr = Packs.errors();
    Packs.Index index = Packs.parseIndex(indexJson, ixErr);
    T.check("example index parses", ixErr.ok());
    if (!ixErr.ok()) System.out.println("  " + ixErr.errors);
    Packs.Errors ver = Packs.errors();
    Packs.verifyBytes(pack, exampleBytes, Collections.<String, byte[]>emptyMap(), index.get("qa-auditor-starter"), ver);
    T.check("example bytes match the index", ver.ok());
    if (!ver.ok()) System.out.println("  " + ver.errors);

    Packs.Errors tamper = Packs.errors();
    byte[] wrong = Arrays.copyOf(exampleBytes, exampleBytes.length);
    wrong[wrong.length - 2] ^= 0x01;
    Packs.verifyBytes(pack, wrong, Collections.<String, byte[]>emptyMap(), index.get("qa-auditor-starter"), tamper);
    T.check("tampered pack.json is refused", !tamper.ok());

    refuse("unknown field", example.replace("\"schemaVersion\": 1", "\"schemaVersion\": 1, \"policy\": \"allow_cloud\""), "policy");
    refuse("missing license", example.replace("\"license\": \"MIT\",", ""), "license");
    refuse("bad id", example.replace("qa-auditor-starter", "QA Auditor"), "kebab-case");
    refuse("empty bots", example.replaceAll("\"bots\": \\[[\\s\\S]*\\]", "\"bots\": []"), "at least one");
    String withNul = new JSONObject(example).put("author", "x\u0000y").toString();
    refuse("NUL in author", withNul, "NUL");
    refuse("too new schema", example.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"), "schemaVersion");
    Packs.Errors over = Packs.errors();
    char[] big = new char[Packs.MAX_PACK_JSON + 2];
    Arrays.fill(big, 'x');
    Packs.parseManifest(new String(big), over);
    T.check("oversized pack.json refused", !over.ok());

    String extraBot = example.replace(
        "\"roleHint\": \"test qa review audit security defect regression edge case verify\"",
        "\"roleHint\": \"test\",\n      \"model\": \"gpt\"");
    refuse("bot model field refused", extraBot, "model");

    String withTool =
        example.replace("\"bots\"", "\"routineTemplates\": [{\"id\":\"morning-brief\",\"title\":\"Morning brief\",\"blurb\":\"A short daily briefing.\",\"target\":\"PHONE\",\"instruction\":\"Write a brief.\",\"schedule\":{\"type\":\"daily\",\"time\":\"08:00\"},\"tool\":\"remote.command\"}], \"bots\"");
    refuse("template tool field refused", withTool, "tool");

    String goodTemplate =
        example.replace(
            "\"bots\"",
            "\"routineTemplates\": [{\"id\":\"morning-brief\",\"title\":\"Morning brief\",\"blurb\":\"A short daily briefing at 08:00.\",\"target\":\"PHONE\",\"instruction\":\"Write a short morning brief. Do not invent events.\",\"schedule\":{\"type\":\"daily\",\"time\":\"08:00\"}}], \"bots\"");
    Packs.Pack withTpl = ok(goodTemplate);
    T.eq("template parsed", "morning-brief", withTpl.routineTemplates.get(0).id);
    T.check("template schedule kept", withTpl.routineTemplates.get(0).scheduleJson.contains("08:00"));

    String weeklyMissingDays =
        goodTemplate.replace("{\"type\":\"daily\",\"time\":\"08:00\"}", "{\"type\":\"weekly\",\"time\":\"09:00\"}");
    refuse("weekly without days refused", weeklyMissingDays, "days");

    String styleBad =
        example.replace(
            "\"bots\"",
            "\"styleProfiles\": [{\"name\":\"Casual\",\"scope\":\"global\",\"examples\":[\"Call me at 555-123-4567\"]}], \"bots\"");
    refuse("style example with digits refused", styleBad, "example");

    String styleOk =
        example.replace(
            "\"bots\"",
            "\"styleProfiles\": [{\"name\":\"Casual\",\"scope\":\"global\",\"examples\":[\"Thanks, that helps.\"]}], \"bots\"");
    Packs.Pack styled = ok(styleOk);
    T.eq("style name", "Casual", styled.styleProfiles.get(0).name);

    String badAvatar =
        example.replace(
            "\"symbol\": \"◎\"",
            "\"symbol\": \"◎\", \"avatar\": {\"file\": \"../secret.png\", \"sha256\": \"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"}");
    refuse("avatar path traversal refused", badAvatar, "avatar");

    T.throwsIae("http repo refused", () -> Packs.parseRepo("http://github.com/Victorious93/victorbots-packs"));
    T.throwsIae("credentials refused", () -> Packs.parseRepo("https://user:pass@github.com/Victorious93/victorbots-packs"));
    T.throwsIae("other host refused", () -> Packs.parseRepo("https://gitlab.com/Victorious93/victorbots-packs"));
    T.throwsIae("short commit refused", () -> Packs.parseCommit("abc"));
    Packs.Source src = Packs.parseRepo("https://github.com/Victorious93/victorbots-packs.git");
    T.eq("owner from URL", "Victorious93", src.owner);
    T.eq("repo from URL", "victorbots-packs", src.repo);
    T.eq("slash form", "Victorious93/victorbots-packs", Packs.parseRepo("Victorious93/victorbots-packs").slug());
    String sha = "0123456789abcdef0123456789abcdef01234567";
    T.eq(
        "raw URL is pinned",
        "https://raw.githubusercontent.com/Victorious93/victorbots-packs/" + sha + "/index.json",
        Packs.rawUrl(src, sha, "index.json"));
    T.throwsIae("raw path traversal refused", () -> Packs.rawUrl(src, sha, "../index.json"));
    T.check("github.com is an allowed fetch host", Packs.allowedFetchHost("github.com"));
    T.check("raw.githubusercontent.com is allowed", Packs.allowedFetchHost("raw.githubusercontent.com"));
    T.check("other hosts are not allowed", !Packs.allowedFetchHost("example.com"));
    T.eq("store owner", "Victorious93", Packs.STORE_OWNER);
    T.eq("store repo", "victorbots-packs", Packs.STORE_REPO);

    T.check("0.2.0 is older than 0.3.0", Packs.cmpSemver("0.2.0", "0.3.0") < 0);
    Packs.Errors tooOld = Packs.errors();
    T.check("old app refused", !Packs.appNewEnough("1.0.0", "0.2.0", tooOld) && !tooOld.ok());

    // Source guards: validator stays pure Java and does not go through Gateway.
    String srcCode = read("app/src/main/java/com/victorious/bots/Packs.java");
    T.check("Packs has no android imports", !srcCode.contains("import android."));
    T.check("Packs does not call Provider.chat", !code(srcCode).contains("Provider.chat"));
    T.check("Packs does not mention API keys as stored fields", !srcCode.contains("sk-") && !srcCode.contains("api_key="));

    T.done();
  }

  private PacksTest() {}
}
