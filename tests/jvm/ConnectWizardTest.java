import com.victorious.bots.ConnectWizard;
import com.victorious.bots.ConnectWizard.*;
import com.victorious.bots.DcaModels;
import com.victorious.bots.Rules;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import java.util.regex.*;

/**
 * Victorious Framework: the guided "Connect DroidCommand" setup. Pure-Java checks of every step state, the test-ask
 * record, the one-request-at-a-time rule, and source scans of the Android screen (which itself was never run on a device).
 */
public final class ConnectWizardTest {
  static final String SRC = "app/src/main/java/com/victorious/bots/";
  static final String PIN = "880051A6D95D38DD8D81E1931E1705480387D593C30943539968E6EF11A0C84D";
  static final String OTHER = "AB".repeat(32);
  static final long NOW = 1_800_000_000_000L;

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  static Input base() {
    Input in = new Input();
    in.now = NOW;
    in.pin = PIN;
    in.installed = true;
    in.signer = Signer.MATCH;
    in.installedFingerprint = PIN;
    return in;
  }

  static Test test(Outcome o, String text, String detail) {
    return new Test(o, NOW - 120_000, text, detail);
  }

  public static void main(String[] a) throws Exception {
    // ---- 1. not installed
    Input in = new Input();
    in.now = NOW;
    in.pin = PIN;
    View v = ConnectWizard.evaluate(in);
    T.eq("four steps", 4, v.rows.size());
    T.eq("not installed: step 1 fails", Status.FAILED, v.row(Step.INSTALLED).status);
    T.eq("not installed: offers install", Action.INSTALL, v.row(Step.INSTALLED).action);
    T.check("not installed: fix names the releases page", v.row(Step.INSTALLED).fix.contains("releases page"));
    T.eq("not installed: signer blocked", Status.BLOCKED, v.row(Step.SIGNER).status);
    T.eq("not installed: pairing blocked", Status.BLOCKED, v.row(Step.ALLOWED).status);
    T.eq("not installed: test blocked", Status.BLOCKED, v.row(Step.TEST).status);
    T.check("not installed: cannot send", !v.canSendTest && v.sendBlockedReason.contains("Install"));
    T.check("not installed: not connected", !v.connected);
    T.check("not installed: summary step 1", v.summary.startsWith("Step 1 of 4"));
    T.check("downloads link is DroidCommand's own GitHub releases over HTTPS", ConnectWizard.DOWNLOADS.equals("https://github.com/Victorious93/droidcommand-AI/releases"));
    // even a stale "verified before" flag cannot make a missing app look connected
    in.verifiedBefore = true;
    in.last = test(Outcome.REPLIED, "hi", "");
    T.check("not installed + old success: still not connected", !ConnectWizard.evaluate(in).connected);

    // ---- 2. signer states
    in = base();
    in.signer = Signer.MISMATCH;
    in.installedFingerprint = OTHER;
    v = ConnectWizard.evaluate(in);
    T.eq("mismatch: step 2 fails", Status.FAILED, v.row(Step.SIGNER).status);
    T.eq("mismatch: offers fingerprint comparison", Action.SHOW_FINGERPRINT, v.row(Step.SIGNER).action);
    T.check("mismatch: names both fingerprints", v.row(Step.SIGNER).detail.contains("AB:AB:AB\u2026AB:AB") && v.row(Step.SIGNER).detail.contains("88:00:51\u2026C8:4D"));
    T.check("mismatch: says nothing is sent", v.row(Step.SIGNER).detail.contains("sends nothing"));
    T.check("mismatch: warns against copying the new fingerprint", v.row(Step.SIGNER).fix.startsWith("Do not just copy"));
    T.eq("mismatch: pairing blocked", Status.BLOCKED, v.row(Step.ALLOWED).status);
    T.check("mismatch: cannot send", !v.canSendTest && v.sendBlockedReason.contains("certificate"));
    T.check("mismatch: summary step 2", v.summary.startsWith("Step 2 of 4"));
    in.verifiedBefore = true;
    in.last = test(Outcome.REPLIED, "old", "");
    T.check("mismatch + old success: not connected, cannot send", !ConnectWizard.evaluate(in).connected && !ConnectWizard.evaluate(in).canSendTest);
    for (Signer s : new Signer[] {Signer.UNAVAILABLE, Signer.ERROR, Signer.NOT_CHECKED}) {
      in = base();
      in.signer = s;
      v = ConnectWizard.evaluate(in);
      T.check(s + ": step 2 not ok", v.row(Step.SIGNER).status != Status.OK);
      T.eq(s + ": check again", Action.CHECK_AGAIN, v.row(Step.SIGNER).action);
      T.check(s + ": cannot send", !v.canSendTest);
    }
    in = base();
    in.customPin = true;
    T.check("custom pin is pointed out", ConnectWizard.evaluate(in).row(Step.SIGNER).detail.contains("pin you saved yourself"));
    in.customPin = false;
    T.check("default pin is not called custom", !ConnectWizard.evaluate(in).row(Step.SIGNER).detail.contains("saved yourself"));

    // ---- 3/4. signer ok, nothing sent yet
    in = base();
    v = ConnectWizard.evaluate(in);
    T.eq("fresh: installed ok", Status.OK, v.row(Step.INSTALLED).status);
    T.eq("fresh: signer ok", Status.OK, v.row(Step.SIGNER).status);
    T.eq("fresh: pairing unknown (VictorBots cannot ask)", Status.UNKNOWN, v.row(Step.ALLOWED).status);
    T.eq("fresh: open DroidCommand for pairing", Action.OPEN_DROIDCOMMAND, v.row(Step.ALLOWED).action);
    T.check("fresh: pairing fix names DroidCommand's Password pairing setting", v.row(Step.ALLOWED).fix.contains("Password pairing") && v.row(Step.ALLOWED).fix.contains("Allow password pairing"));
    T.eq("fresh: test unknown", Status.UNKNOWN, v.row(Step.TEST).status);
    T.eq("fresh: send test offered", Action.SEND_TEST, v.row(Step.TEST).action);
    T.check("fresh: can send", v.canSendTest && v.sendBlockedReason.isEmpty());
    T.check("fresh: not connected", !v.connected);
    T.check("fresh: summary step 3", v.summary.startsWith("Step 3 of 4"));
    T.check("spoken step text", v.row(Step.SIGNER).spoken().startsWith("Step 2 of 4, Signing certificate matches the pin: Done."));

    // ---- one request at a time
    in = base();
    in.otherBusy = true;
    v = ConnectWizard.evaluate(in);
    T.check("another DroidCommand request waiting: cannot send", !v.canSendTest && v.sendBlockedReason.contains("Another DroidCommand request"));
    in = base();
    in.testSince = NOW - 30_000;
    v = ConnectWizard.evaluate(in);
    T.eq("pending: pairing waiting", Status.WAITING, v.row(Step.ALLOWED).status);
    T.eq("pending: test waiting", Status.WAITING, v.row(Step.TEST).status);
    T.eq("pending: stop waiting offered", Action.STOP_WAITING, v.row(Step.TEST).action);
    T.check("pending: says it is not resent", v.row(Step.TEST).fix.contains("not sent again"));
    T.check("pending: cannot send a second", !v.canSendTest);
    in.testSince = NOW - ConnectWizard.PENDING_MS - 1;
    T.check("stale pending stops blocking", ConnectWizard.evaluate(in).canSendTest);
    in.testSince = NOW + 60_000; // clock moved back: do not block for ever
    T.check("future pending marker does not block", ConnectWizard.evaluate(in).canSendTest);
    T.check("busy: chat reply", ConnectWizard.busy(7, 0, 0, 300_000, 0, NOW));
    T.check("busy: exec job", ConnectWizard.busy(0, 3, 0, 300_000, 0, NOW));
    T.check("busy: fresh model list", ConnectWizard.busy(0, 0, NOW - 1000, 300_000, 0, NOW));
    T.check("not busy: stale model list", !ConnectWizard.busy(0, 0, NOW - 300_001, 300_000, 0, NOW));
    T.check("busy: test ask", ConnectWizard.busy(0, 0, 0, 300_000, NOW - 1000, NOW));
    T.check("not busy: nothing", !ConnectWizard.busy(0, 0, 0, 300_000, 0, NOW));

    // ---- outcomes
    in = base();
    in.last = test(Outcome.REPLIED, "Received your test, VictorBots.", "Model used: local:gemma");
    v = ConnectWizard.evaluate(in);
    T.eq("replied: pairing ok", Status.OK, v.row(Step.ALLOWED).status);
    T.eq("replied: test ok", Status.OK, v.row(Step.TEST).status);
    T.check("replied: shows the reply", v.row(Step.TEST).detail.contains("Received your test, VictorBots.") && v.row(Step.TEST).detail.contains("2 min ago"));
    T.check("replied: shows the reported model", v.row(Step.TEST).detail.contains("local:gemma"));
    T.check("replied: connected", v.connected && v.summary.startsWith("Connected."));
    T.check("replied: may test again", v.canSendTest);

    in = base();
    in.last = test(Outcome.REFUSED, "", "DroidCommand cancelled or refused the test ask.");
    v = ConnectWizard.evaluate(in);
    T.eq("refused: pairing needs a fix", Status.FAILED, v.row(Step.ALLOWED).status);
    T.check("refused: explains pairing in DroidCommand", v.row(Step.ALLOWED).fix.contains("Password pairing") && v.row(Step.ALLOWED).fix.contains("names VictorBots") && v.row(Step.ALLOWED).fix.contains("revoke"));
    T.eq("refused: test failed", Status.FAILED, v.row(Step.TEST).status);
    T.check("refused: not connected", !v.connected && v.summary.startsWith("Step 3 of 4"));
    in.verifiedBefore = true;
    v = ConnectWizard.evaluate(in);
    T.eq("refused after an old success: the refusal wins", Status.FAILED, v.row(Step.ALLOWED).status);
    T.check("refused after an old success: not connected", !v.connected);

    in = base();
    in.last = test(Outcome.FAILED, "", DcaModels.parseAssist("{\"v\":1,\"ok\":false,\"error\":\"no_provider\"}").message);
    v = ConnectWizard.evaluate(in);
    T.eq("error reply: DroidCommand accepted the caller", Status.OK, v.row(Step.ALLOWED).status);
    T.eq("error reply: test failed", Status.FAILED, v.row(Step.TEST).status);
    T.check("error reply: fix points at DroidCommand's provider setup", v.row(Step.TEST).fix.contains("chat model or provider"));
    T.check("error reply: not connected", !v.connected && v.summary.startsWith("Step 4 of 4"));

    in = base();
    in.last = ConnectWizard.notSent("DroidCommand's text interface could not be opened.", NOW);
    v = ConnectWizard.evaluate(in);
    T.eq("not sent: test failed", Status.FAILED, v.row(Step.TEST).status);
    T.check("not sent: says why", v.row(Step.TEST).detail.contains("could not be opened"));
    T.check("not sent: no reason still says so", ConnectWizard.notSent(null, NOW).detail.contains("did not leave VictorBots"));

    in = base();
    in.verifiedBefore = true;
    v = ConnectWizard.evaluate(in);
    T.eq("linked before (chat reply): pairing ok", Status.OK, v.row(Step.ALLOWED).status);
    T.check("linked before: suggests a fresh test", v.summary.startsWith("Linked before"));

    // ---- result mapping
    Test t = ConnectWizard.result(false, null, NOW);
    T.eq("cancel -> refused", Outcome.REFUSED, t.outcome);
    t = ConnectWizard.result(true, DcaModels.parseAssist("{\"v\":1,\"ok\":true,\"text\":\"Hello\",\"model_used\":\"openai:gpt-4o-mini\"}"), NOW);
    T.check("ok -> replied with text and model", t.outcome == Outcome.REPLIED && t.text.equals("Hello") && t.detail.contains("openai:gpt-4o-mini"));
    t = ConnectWizard.result(true, DcaModels.parseAssist("{\"v\":1,\"ok\":false,\"error\":\"unknown_model\"}"), NOW);
    T.check("unknown_model -> failed, nothing retried", t.outcome == Outcome.FAILED && !t.detail.isEmpty());
    t = ConnectWizard.result(true, DcaModels.parseAssist("not json"), NOW);
    T.eq("unreadable -> failed", Outcome.FAILED, t.outcome);
    t = ConnectWizard.result(true, DcaModels.parseAssist("{\"v\":1,\"ok\":true,\"text\":\"\"}"), NOW);
    T.eq("empty text -> failed, never a success", Outcome.FAILED, t.outcome);
    T.eq("RESULT_OK with no data -> failed", Outcome.FAILED, ConnectWizard.result(true, null, NOW).outcome);

    // ---- stored record
    Test r = new Test(Outcome.REPLIED, NOW, "Hi there", "Model used: x");
    Test back = Test.fromJson(r.toJson());
    T.check("round trip", back.outcome == Outcome.REPLIED && back.at == NOW && back.text.equals("Hi there") && back.detail.equals("Model used: x"));
    T.eq("garbage -> none", Outcome.NONE, Test.fromJson("{oops").outcome);
    T.eq("unknown outcome -> none", Outcome.NONE, Test.fromJson("{\"outcome\":\"HACKED\"}").outcome);
    T.eq("stored pending -> none", Outcome.NONE, Test.fromJson("{\"outcome\":\"PENDING\",\"at\":1}").outcome);
    T.eq("replied without text -> none", Outcome.NONE, Test.fromJson("{\"outcome\":\"REPLIED\",\"text\":\"\"}").outcome);
    T.eq("null -> none", Outcome.NONE, Test.fromJson(null).outcome);
    StringBuilder big = new StringBuilder();
    for (int i = 0; i < 5000; i++) big.append('x');
    T.check("long reply is clipped", new Test(Outcome.REPLIED, NOW, big.toString(), "").text.length() <= ConnectWizard.MAX_REPLY + 1);
    T.check("clip never ends in half a surrogate pair", !Character.isHighSurrogate(new Test(Outcome.REPLIED, NOW, "a".repeat(ConnectWizard.MAX_REPLY - 1) + "\uD83D\uDE00", "").text.charAt(ConnectWizard.MAX_REPLY - 2)));

    // ---- the fixed test ask
    List<Rules.Turn> turns = ConnectWizard.testTurns();
    T.check("test ask is two fixed turns", turns.size() == 2 && turns.get(0).role.equals("system") && turns.get(1).role.equals("user"));
    T.check("test ask is short and has no placeholders", turns.get(0).content.length() + turns.get(1).content.length() < 400 && !turns.get(1).content.contains("%s") && !turns.get(1).content.contains("{"));
    boolean immutable;
    try { turns.set(0, new Rules.Turn("user", "x")); immutable = false; } catch (UnsupportedOperationException e) { immutable = true; }
    T.check("test turns are immutable", immutable);

    // ---- home card and formatting
    T.check("home card on first run", ConnectWizard.showHomeCard(false, false));
    T.check("home card hidden after a reply", !ConnectWizard.showHomeCard(true, false));
    T.check("home card hidden by the owner", !ConnectWizard.showHomeCard(false, true));
    T.eq("short fingerprint", "88:00:51\u2026C8:4D", ConnectWizard.shortFp(PIN));
    T.eq("short fingerprint of a non-fingerprint is unchanged", "abc", ConnectWizard.shortFp("abc"));

    // ---- the pin: README and DcaBridge agree, unchanged
    String bridge = read(SRC + "DcaBridge.java"), readme = read("README.md");
    Matcher pm = Pattern.compile("DEBUG_PIN\\s*=\\s*\"([0-9A-F]{64})\"").matcher(bridge);
    T.check("DcaBridge.DEBUG_PIN found", pm.find());
    String pin = pm.group(1);
    T.eq("DcaBridge.DEBUG_PIN is the pinned DroidCommand debug signer", PIN, pin);
    T.check("README prints the same pin", readme.contains(ConnectWizard.colons(pin)));
    T.eq("colon form", "88:00:51:A6:D9:5D:38:DD:8D:81:E1:93:1E:17:05:48:03:87:D5:93:C3:09:43:53:99:68:E6:EF:11:A0:C8:4D", ConnectWizard.colons(pin));
    T.check("the pin literal lives only in DcaBridge", countFiles(pin) == 1);

    // ---- source scans of the Android side (never run on a device here)
    String screen = code(read(SRC + "ConnectScreen.java")), main = code(read(SRC + "MainActivity.java")), more = code(read(SRC + "MoreScreens.java")), prov = code(read(SRC + "ProvidersScreen.java")), wiz = code(read(SRC + "ConnectWizard.java"));
    String manifest = read("app/src/main/AndroidManifest.xml");
    T.check("manifest <queries> names DroidCommand (package visibility on Android 11+)", Pattern.compile("(?s)<queries>.*<package android:name=\"ai\\.droidcommand\\.app\"\\s*/>.*</queries>").matcher(manifest).find());
    T.check("screen reuses DcaBridge's fingerprint and pin check", screen.contains("DcaBridge.fingerprint(h.act())") && screen.contains("DcaBridge.verify(h.act(), pin)"));
    T.check("screen checks the pin again before sending and on the reply", count(screen, "DcaBridge.verify(h.act(), pin())") == 2);
    T.check("test ask uses the existing COMPANION_ASSIST request with no model", screen.contains("DcaBridge.request(ConnectWizard.testTurns(), null)") && count(screen, "DcaBridge.request(") == 1);
    T.check("test ask goes through the host with its own request code", screen.contains("h.startForResult(request, MainActivity.DCA_TEST)") && !screen.contains("startActivityForResult"));
    T.check("pending marker is written before the screen opens", screen.indexOf("putLong(ConnectWizard.PREF_PENDING") < screen.indexOf("h.startForResult(request"));
    T.check("screen refuses while another DroidCommand request waits", screen.contains("otherBusy(p, now) || ConnectWizard.testPending("));
    T.check("no pairing code in VictorBots", !screen.contains("\"pair\"") && !screen.contains("needChallenge") && !screen.contains("Hmac") && !screen.contains("PBKDF2") && !wiz.contains("\"pair\"") && !wiz.contains("Hmac"));
    T.check("no execution, tools or COMPANION_EXEC from the wizard", !screen.contains("DcaExec") && !screen.contains("ActionGate") && !screen.contains("CommsClient") && !wiz.contains("DcaExec"));
    T.check("DroidCommand is opened only by its own launcher intent", screen.contains("getLaunchIntentForPackage(DcaBridge.PACKAGE)") && !screen.contains("setComponent(") && !screen.contains("setClassName("));
    T.check("a test reply logs as a diagnostic in the usage ledger", screen.contains("logDroidCommand(0, Policy.Purpose.DIAGNOSTIC"));
    T.check("only a replied test marks the link verified", screen.contains("if (t.outcome == ConnectWizard.Outcome.REPLIED) e.putBoolean(\"dca_verified\", true)") && count(screen, "\"dca_verified\", true") == 1);
    T.check("step cards are described for screen readers", screen.contains("c.setContentDescription(r.spoken())"));
    T.check("summary is announced when it changes", screen.contains("ACCESSIBILITY_LIVE_REGION_POLITE"));
    T.check("MainActivity routes DCA_TEST to the screen", main.contains("DCA_TEST = 50") && main.contains("else if (request == DCA_TEST) connect.onTestResult(result, data)"));
    T.check("chat, model list and test share one busy rule", main.contains("ConnectWizard.busy(prefs.getLong(\"dca_reply\", 0), prefs.getLong(\"dca_exec_job\", 0), prefs.getLong(\"dca_models_pending\", 0), MODELS_PENDING_MS, prefs.getLong(ConnectWizard.PREF_PENDING, 0)"));
    T.check("entry: first-run card on the Bots screen", main.contains("connect.homeCard(body)"));
    T.check("entry: chat provider picker", main.contains("Set up the DroidCommand link (guided)") && main.contains("go(\"More\", \"connect\", 0)"));
    T.check("entry: More menu and route", more.contains("{\"connect\", \"Connect DroidCommand (guided setup)\"") && more.contains("case \"connect\": back(body); connect.render(body); return;"));
    T.check("entry: DroidCommand link page", more.contains("\"Guided setup: Connect DroidCommand\""));
    T.check("entry: DroidCommand provider card", prov.contains("\"Connect DroidCommand (guided setup)\""));
    T.check("wizard model has no Android imports", !Pattern.compile("(?m)^import android\\.").matcher(read(SRC + "ConnectWizard.java")).find());
    T.done();
  }

  static int count(String s, String sub) {
    int n = 0, at = 0;
    while ((at = s.indexOf(sub, at)) >= 0) { n++; at += sub.length(); }
    return n;
  }

  static int countFiles(String needle) throws Exception {
    int n = 0;
    try (DirectoryStream<Path> ds = Files.newDirectoryStream(Paths.get(SRC), "*.java")) {
      for (Path p : ds) if (read(p.toString()).contains(needle)) n++;
    }
    return n;
  }
}
