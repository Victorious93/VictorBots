import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Documentation check for the first phone-run checklist. Reads files only.
 * It does not install the app, talk to a phone, or claim that any checklist step was run on a device.
 */
public final class FirstPhoneRunDocTest {
  static final String VB = "23:CE:FC:35:FA:9B:8C:E1:F5:D3:CC:E7:B1:89:AA:34:0F:F6:50:51:83:4C:C8:99:6E:AD:A0:8D:6A:0F:5B:82";
  static final String DC = "88:00:51:A6:D9:5D:38:DD:8D:81:E1:93:1E:17:05:48:03:87:D5:93:C3:09:43:53:99:68:E6:EF:11:A0:C8:4D";
  static final Pattern FP = Pattern.compile("\\b(?:[0-9A-Fa-f]{2}:){31}[0-9A-Fa-f]{2}\\b");

  static String read(String p) throws IOException {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String norm(String fp) {
    return fp.replace(":", "").toUpperCase(Locale.ROOT);
  }

  static Set<String> fingerprints(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = FP.matcher(text);
    while (m.find()) out.add(m.group().toUpperCase(Locale.ROOT));
    return out;
  }

  static String debugPinFromSource(String src) {
    Matcher m = Pattern.compile("DEBUG_PIN\\s*=\\s*\"([0-9A-Fa-f]+)\"").matcher(src.replaceAll("\\s+", " "));
    // The constant may be split across lines; join quoted hex after DEBUG_PIN.
    int at = src.indexOf("DEBUG_PIN");
    if (at < 0) return "";
    String tail = src.substring(at, Math.min(src.length(), at + 400));
    Matcher q = Pattern.compile("\"([0-9A-Fa-f]+)\"").matcher(tail);
    return q.find() ? q.group(1).toUpperCase(Locale.ROOT) : "";
  }

  public static void main(String[] args) throws Exception {
    Path docPath = Paths.get("docs/FIRST_PHONE_RUN.md");
    T.check("docs/FIRST_PHONE_RUN.md exists", Files.isRegularFile(docPath));
    String doc = Files.isRegularFile(docPath) ? read("docs/FIRST_PHONE_RUN.md") : "";
    String readme = read("README.md");
    String bridge = read("app/src/main/java/com/victorious/bots/DcaBridge.java");

    T.check("checklist contains the VictorBots debug signer exactly", doc.contains(VB));
    T.check("checklist contains the DroidCommand debug signer pin exactly", doc.contains(DC));
    T.check("README still publishes the VictorBots debug signer", readme.contains(VB));
    T.check("README still publishes the DroidCommand debug signer pin", readme.contains(DC));
    T.eq("DcaBridge.DEBUG_PIN matches the DroidCommand pin in the checklist", norm(DC), debugPinFromSource(bridge));

    Set<String> inDoc = fingerprints(doc);
    T.check("checklist names at least the two signer fingerprints", inDoc.contains(VB) && inDoc.contains(DC));
    for (String fp : inDoc) {
      boolean known = fp.equals(VB) || fp.equals(DC);
      T.check("fingerprint in checklist is a known repo pin: " + fp, known);
    }

    String[] sections = {
      "Prerequisites",
      "Install and verify the signer",
      "First launch",
      "starter bots",
      "Create and edit a bot",
      "Persistent chats and chat search",
      "COMPANION_ASSIST",
      "Connect DroidCommand",
      "mismatched signer",
      "one outstanding request",
      "HTTPS",
      "Keystore",
      "Daily cloud budget",
      "Redirect",
      "Outside content",
      "Ask a bot",
      "character card",
      "Markdown",
      "Compare",
      "Capability browser",
      "App & task access",
      "Allowed accounts",
      "Resource scheduling",
      "PC runner",
      "Bot packs",
      "14",
      "TalkBack",
      "tablet",
      "workspace",
      "Self-check",
      "Copy report",
      "How to report results back",
      "not been run on a physical phone"
    };
    String lower = doc.toLowerCase(Locale.ROOT);
    for (String s : sections) {
      T.check("checklist mentions: " + s, lower.contains(s.toLowerCase(Locale.ROOT)));
    }

    T.check("checklist has pass/fail/notes slots", doc.contains("[ ] pass / [ ] fail / notes"));
    T.check("checklist does not claim a completed device run", !lower.contains("verified on a physical") && !lower.contains("passed on a physical phone"));
    T.check("README links the checklist", readme.contains("docs/FIRST_PHONE_RUN.md"));
    T.check("VERIFICATION.md links the checklist", read("VERIFICATION.md").contains("docs/FIRST_PHONE_RUN.md"));
    T.check("docs/ROADMAP.md links the checklist", read("docs/ROADMAP.md").contains("docs/FIRST_PHONE_RUN.md"));
    T.check("CHANGELOG.md links the checklist", read("CHANGELOG.md").contains("docs/FIRST_PHONE_RUN.md"));
    T.done();
  }
}
