package com.victorious.bots;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Victorious Framework: the pure-Java model behind the guided "Connect DroidCommand" screen ({@code ConnectScreen}).
 *
 * <p>It turns four observations into four steps with a plain-English status and fix each: (1) is DroidCommand AI
 * installed, (2) does its single signing certificate match the trusted pin ({@code DcaBridge.verify} does the check;
 * this class only classifies its outcome), (3) has DroidCommand let VictorBots in (pairing and the Allow tap happen
 * only inside DroidCommand; VictorBots learns it only from a reply), and (4) the last test ask's outcome.
 *
 * <p>Nothing here pairs, approves or executes anything. The test ask is one fixed message with no chat, bot,
 * memory or model id in it, sent over the existing COMPANION_ASSIST path, one DroidCommand request at a time.
 * {@code ConnectWizardTest} covers every state.
 */
public final class ConnectWizard {
  /** Where DroidCommand AI builds are published (its own repository; VictorBots does not ship it). */
  public static final String DOWNLOADS = "https://github.com/Victorious93/droidcommand-AI/releases";

  /** Settings keys (private "settings" preferences; never in the database or a backup). */
  public static final String PREF_PENDING = "dca_test_pending", PREF_LAST = "dca_test_last", PREF_CARD_HIDDEN = "connect_card_hidden";

  /** A test ask older than this is treated as abandoned so it cannot block DroidCommand requests for good. */
  public static final long PENDING_MS = 5 * 60 * 1000L;

  /** Longest reply text kept for display. */
  public static final int MAX_REPLY = 2000;

  /** The fixed test ask. No chat text, bot instructions, memory, attachment or model id is ever added to it. */
  public static final String TEST_SYSTEM =
      "This is a connection test from the VictorBots app on this phone. It contains no user data.";

  public static final String TEST_USER = "Reply with one short sentence confirming you received this test from VictorBots.";

  public static List<Rules.Turn> testTurns() {
    return Collections.unmodifiableList(Arrays.asList(new Rules.Turn("system", TEST_SYSTEM), new Rules.Turn("user", TEST_USER)));
  }

  public enum Step {
    INSTALLED("DroidCommand AI installed"),
    SIGNER("Signing certificate matches the pin"),
    ALLOWED("DroidCommand lets VictorBots in (paired, Allow tapped)"),
    TEST("Test reply");

    public final String title;

    Step(String t) {
      title = t;
    }
  }

  public enum Status {
    OK("Done"),
    FAILED("Needs a fix"),
    WAITING("Waiting for DroidCommand"),
    UNKNOWN("Not known yet"),
    BLOCKED("Finish the step above first");

    public final String label;

    Status(String l) {
      label = l;
    }
  }

  /** What the owner can tap for a step. The screen maps each to a button; NONE shows no button. */
  public enum Action {
    NONE(""),
    INSTALL("Get DroidCommand AI"),
    CHECK_AGAIN("Check again"),
    SHOW_FINGERPRINT("Compare fingerprints"),
    OPEN_DROIDCOMMAND("Open DroidCommand to set up pairing"),
    SEND_TEST("Send test ask"),
    STOP_WAITING("Stop waiting for the test reply");

    public final String label;

    Action(String l) {
      label = l;
    }
  }

  /** How {@code DcaBridge.fingerprint} and {@code DcaBridge.verify} turned out on the phone. */
  public enum Signer {
    NOT_CHECKED,
    MATCH,
    MISMATCH,
    /** No signer, or more than one: {@code DcaBridge.fingerprint} refuses it. */
    UNAVAILABLE,
    ERROR
  }

  // ------------------------------------------------------------------ test ask outcome
  public enum Outcome {
    NONE,
    PENDING,
    REPLIED,
    /** RESULT_CANCELED: not paired, Allow denied, wrong caller certificate, or an older build without the entry. */
    REFUSED,
    /** DroidCommand answered {@code ok:false} (for example no provider configured) or an unreadable reply. */
    FAILED,
    /** The request never left VictorBots (the screen could not be opened, or the pin check failed first). */
    NOT_SENT
  }

  public static final class Test {
    public final Outcome outcome;
    public final long at;
    public final String text, detail;

    public Test(Outcome outcome, long at, String text, String detail) {
      this.outcome = outcome == null ? Outcome.NONE : outcome;
      this.at = at;
      this.text = text == null ? "" : clip(text, MAX_REPLY);
      this.detail = detail == null ? "" : clip(detail, 400);
    }

    public static Test none() {
      return new Test(Outcome.NONE, 0, "", "");
    }

    public String toJson() {
      try {
        return new JSONObject().put("outcome", outcome.name()).put("at", at).put("text", text).put("detail", detail).toString();
      } catch (JSONException e) {
        throw new IllegalStateException(e);
      }
    }

    /** Anything unreadable reads as "no test yet", never as a success. */
    public static Test fromJson(String raw) {
      if (raw == null || raw.isEmpty() || raw.length() > 20000) return none();
      try {
        JSONObject o = new JSONObject(raw);
        Outcome oc = Outcome.valueOf(o.optString("outcome", "NONE"));
        if (oc == Outcome.PENDING) return none(); // pending lives only in PREF_PENDING
        if (oc == Outcome.REPLIED && o.optString("text").isEmpty()) return none();
        return new Test(oc, o.optLong("at"), o.optString("text"), o.optString("detail"));
      } catch (JSONException | IllegalArgumentException e) {
        return none();
      }
    }
  }

  /** Maps a COMPANION_ASSIST answer to a stored outcome. {@code ok} is Activity.RESULT_OK; {@code a} may be null. */
  public static Test result(boolean ok, DcaModels.Assist a, long now) {
    if (!ok) return new Test(Outcome.REFUSED, now, "", "DroidCommand cancelled or refused the test ask.");
    if (a == null) return new Test(Outcome.FAILED, now, "", "DroidCommand returned no readable reply.");
    if (a.kind == DcaModels.Kind.OK) return new Test(Outcome.REPLIED, now, a.text, a.modelUsed == null ? "" : "Model used: " + a.modelUsed);
    return new Test(Outcome.FAILED, now, "", a.message);
  }

  public static Test notSent(String why, long now) {
    return new Test(Outcome.NOT_SENT, now, "", why == null || why.isEmpty() ? "The test ask did not leave VictorBots." : why);
  }

  // ------------------------------------------------------------------ one request at a time
  /**
   * True while any DroidCommand request VictorBots made is still waiting: a chat reply, a job request, a model list
   * or a test ask. Stale model-list and test markers (older than five minutes) stop blocking.
   */
  public static boolean busy(long chatReply, long execJob, long modelsSince, long modelsWindowMs, long testSince, long now) {
    if (chatReply != 0 || execJob != 0) return true;
    if (modelsSince != 0 && now - modelsSince < modelsWindowMs) return true;
    return testPending(testSince, now);
  }

  public static boolean testPending(long testSince, long now) {
    return testSince != 0 && now - testSince >= 0 && now - testSince < PENDING_MS;
  }

  // ------------------------------------------------------------------ the steps
  public static final class Input {
    public boolean installed;
    public Signer signer = Signer.NOT_CHECKED;
    /** Installed fingerprint as 64 hex digits, when it could be read. */
    public String installedFingerprint = "";
    /** The pin VictorBots trusts (normalised 64 hex digits). */
    public String pin = "";
    /** True when the trusted pin is not the default {@code DcaBridge.DEBUG_PIN} (the owner saved another one). */
    public boolean customPin;
    /** A consented reply arrived before (chat or test) and the pin has not changed since. */
    public boolean verifiedBefore;
    public Test last = Test.none();
    public long testSince;
    /** Another DroidCommand request (chat, job, model list) is waiting. */
    public boolean otherBusy;
    public long now;
  }

  public static final class Row {
    public final Step step;
    public final Status status;
    public final String detail, fix;
    public final Action action;

    Row(Step step, Status status, String detail, String fix, Action action) {
      this.step = step;
      this.status = status;
      this.detail = detail;
      this.fix = fix;
      this.action = action;
    }

    /** What a screen reader announces for the whole step card. */
    public String spoken() {
      return "Step " + (step.ordinal() + 1) + " of " + Step.values().length + ", " + step.title + ": " + status.label + ". " + detail + (fix.isEmpty() ? "" : " " + fix);
    }
  }

  public static final class View {
    public final List<Row> rows;
    public final String summary;
    public final boolean connected, canSendTest;
    public final String sendBlockedReason;

    View(List<Row> rows, String summary, boolean connected, boolean canSendTest, String sendBlockedReason) {
      this.rows = Collections.unmodifiableList(rows);
      this.summary = summary;
      this.connected = connected;
      this.canSendTest = canSendTest;
      this.sendBlockedReason = sendBlockedReason;
    }

    public Row row(Step s) {
      return rows.get(s.ordinal());
    }
  }

  public static View evaluate(Input in) {
    List<Row> rows = new ArrayList<>();
    boolean pending = testPending(in.testSince, in.now);
    Test last = in.last == null ? Test.none() : in.last;

    // 1. installed
    if (in.installed) rows.add(new Row(Step.INSTALLED, Status.OK, "DroidCommand AI (ai.droidcommand.app) is on this phone.", "", Action.NONE));
    else
      rows.add(new Row(Step.INSTALLED, Status.FAILED, "VictorBots cannot find DroidCommand AI (ai.droidcommand.app) on this phone.",
          "Install a DroidCommand AI build from its releases page, open it once, then come back and tap Check again. VictorBots does not include DroidCommand.",
          Action.INSTALL));

    // 2. signer
    String pinNote = in.customPin ? " You are trusting a pin you saved yourself, not the default DroidCommand development pin." : "";
    boolean signerOk = false;
    if (!in.installed) rows.add(new Row(Step.SIGNER, Status.BLOCKED, "Checked after DroidCommand is installed.", "", Action.NONE));
    else
      switch (in.signer) {
        case MATCH:
          signerOk = true;
          rows.add(new Row(Step.SIGNER, Status.OK, "The installed DroidCommand is signed by " + shortFp(in.pin) + ", the certificate VictorBots trusts." + pinNote, "", Action.NONE));
          break;
        case MISMATCH:
          rows.add(new Row(Step.SIGNER, Status.FAILED,
              "The installed DroidCommand is signed by " + (in.installedFingerprint.isEmpty() ? "an unknown certificate" : shortFp(in.installedFingerprint)) + ", not by the trusted " + shortFp(in.pin) + ". VictorBots sends nothing to it." + pinNote,
              "Do not just copy the new fingerprint into VictorBots. Install DroidCommand from its official releases page, or, if you built and signed DroidCommand yourself, check its fingerprint first and then save it under More, DroidCommand link.",
              Action.SHOW_FINGERPRINT));
          break;
        case UNAVAILABLE:
          rows.add(new Row(Step.SIGNER, Status.FAILED, "Android reports no single signing certificate for DroidCommand, so it cannot be checked. VictorBots sends nothing to it.",
              "Reinstall DroidCommand AI from its releases page, then tap Check again.", Action.CHECK_AGAIN));
          break;
        case ERROR:
          rows.add(new Row(Step.SIGNER, Status.FAILED, "The certificate check could not run on this phone. VictorBots sends nothing until it passes.", "Tap Check again. If it keeps failing, reinstall DroidCommand AI.", Action.CHECK_AGAIN));
          break;
        default:
          rows.add(new Row(Step.SIGNER, Status.UNKNOWN, "Not checked yet.", "Tap Check again.", Action.CHECK_AGAIN));
      }

    // 3. allowed / paired (DroidCommand's decision; known only from its answers)
    // A reply (even an error reply) means DroidCommand accepted VictorBots as the caller; a refusal since then wins.
    boolean allowed = signerOk && (last.outcome == Outcome.REPLIED || last.outcome == Outcome.FAILED || (in.verifiedBefore && last.outcome != Outcome.REFUSED));
    if (!signerOk) rows.add(new Row(Step.ALLOWED, Status.BLOCKED, "Pairing is checked after the certificate matches.", "", Action.NONE));
    else if (pending) rows.add(new Row(Step.ALLOWED, Status.WAITING, "DroidCommand is showing its own screen. Pairing and Allow happen there, not in VictorBots.", "", Action.NONE));
    else if (allowed) rows.add(new Row(Step.ALLOWED, Status.OK, "DroidCommand answered VictorBots, so it has let VictorBots in. It still asks you to Allow every request.", "", Action.NONE));
    else if (last.outcome == Outcome.REFUSED)
      rows.add(new Row(Step.ALLOWED, Status.FAILED, "DroidCommand refused the last test ask. Usually VictorBots is not paired yet, or Allow was not tapped.",
          "In DroidCommand open Settings, then Password pairing: save a pairing password (8 characters or more) and switch on Allow password pairing. Come back, tap Send test ask, check that DroidCommand names VictorBots as the caller, type the pairing password there and tap Allow. If VictorBots was reinstalled with a different key, revoke the old link in DroidCommand first.",
          Action.OPEN_DROIDCOMMAND));
    else
      rows.add(new Row(Step.ALLOWED, Status.UNKNOWN, "DroidCommand does not tell other apps whether they are paired. VictorBots finds out when the test ask is answered.",
          "First time: in DroidCommand open Settings, then Password pairing, save a password and switch on Allow password pairing. Then send the test ask and enter that password when DroidCommand asks.",
          Action.OPEN_DROIDCOMMAND));

    // 4. test reply
    String blocked = "";
    if (!in.installed) blocked = "Install DroidCommand AI first.";
    else if (!signerOk) blocked = "The certificate must match the pin first.";
    else if (pending) blocked = "The test ask is already waiting for DroidCommand.";
    else if (in.otherBusy) blocked = "Another DroidCommand request (a chat reply, a job or a model list) is still waiting. Finish it first.";
    boolean canSend = blocked.isEmpty();
    if (!signerOk) rows.add(new Row(Step.TEST, Status.BLOCKED, "Sent after the certificate matches.", "", Action.NONE));
    else if (pending)
      rows.add(new Row(Step.TEST, Status.WAITING, "Sent " + ago(in.now - in.testSince) + ". Waiting for DroidCommand to answer.",
          "If DroidCommand closed without answering, tap Stop waiting. The request is not sent again.", Action.STOP_WAITING));
    else
      switch (last.outcome) {
        case REPLIED:
          rows.add(new Row(Step.TEST, Status.OK, "DroidCommand replied " + ago(in.now - last.at) + ": \u201c" + clip(last.text, 300) + "\u201d" + (last.detail.isEmpty() ? "" : " (" + last.detail + ")"), "", Action.SEND_TEST));
          break;
        case REFUSED:
          rows.add(new Row(Step.TEST, Status.FAILED, "No reply: " + last.detail, "Fix step 3, then tap Send test ask again.", Action.SEND_TEST));
          break;
        case FAILED:
          rows.add(new Row(Step.TEST, Status.FAILED, "DroidCommand answered with an error: " + last.detail,
              "Open DroidCommand and check that it has a chat model or provider set up, then tap Send test ask again.", Action.SEND_TEST));
          break;
        case NOT_SENT:
          rows.add(new Row(Step.TEST, Status.FAILED, "Not sent: " + last.detail, "Tap Check again, then Send test ask.", Action.SEND_TEST));
          break;
        default:
          rows.add(new Row(Step.TEST, Status.UNKNOWN, "No test ask sent yet. It is one fixed message with no chat, bot or memory in it.", "Tap Send test ask. DroidCommand will ask you to Allow it.", Action.SEND_TEST));
      }

    boolean connected = signerOk && allowed && last.outcome != Outcome.FAILED && last.outcome != Outcome.NOT_SENT;
    String summary;
    if (!in.installed) summary = "Step 1 of 4: install DroidCommand AI.";
    else if (!signerOk) summary = "Step 2 of 4: the DroidCommand certificate is not trusted, so nothing is sent.";
    else if (pending) summary = "Waiting for DroidCommand. Finish its screen, then come back.";
    else if (last.outcome == Outcome.REPLIED) summary = "Connected. DroidCommand answered the test ask " + ago(in.now - last.at) + ".";
    else if (connected) summary = "Linked before. Send a test ask to check it still works.";
    else if (last.outcome == Outcome.REFUSED) summary = "Step 3 of 4: DroidCommand has not let VictorBots in yet.";
    else if (last.outcome == Outcome.FAILED || last.outcome == Outcome.NOT_SENT) summary = "Step 4 of 4: the test ask did not get a normal reply.";
    else summary = "Step 3 of 4: pair in DroidCommand, then send the test ask.";
    return new View(rows, summary, connected, canSend, blocked);
  }

  /** The Bots home shows the setup card until a DroidCommand reply arrives or the owner hides it. */
  public static boolean showHomeCard(boolean verifiedBefore, boolean hidden) {
    return !verifiedBefore && !hidden;
  }

  /** "88:00:51…C8:4D" for a 64-hex fingerprint; the input unchanged when it is not one. */
  public static String shortFp(String hex) {
    String h = hex == null ? "" : hex.replace(":", "").toUpperCase(Locale.ROOT);
    if (!h.matches("[0-9A-F]{64}")) return hex == null ? "" : hex;
    return pairs(h.substring(0, 6)) + "\u2026" + pairs(h.substring(60));
  }

  /** Full colon form, as DroidCommand's README and the VictorBots README print it. */
  public static String colons(String hex) {
    String h = hex == null ? "" : hex.replace(":", "").toUpperCase(Locale.ROOT);
    return h.matches("[0-9A-F]+") && h.length() % 2 == 0 ? pairs(h) : (hex == null ? "" : hex);
  }

  private static String pairs(String h) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < h.length(); i += 2) {
      if (b.length() > 0) b.append(':');
      b.append(h, i, i + 2);
    }
    return b.toString();
  }

  static String ago(long ms) {
    if (ms < 0) ms = 0;
    long s = ms / 1000;
    if (s < 60) return "just now";
    if (s < 3600) return (s / 60) + " min ago";
    if (s < 86400) return (s / 3600) + " h ago";
    return (s / 86400) + " d ago";
  }

  static String clip(String s, int n) {
    if (s == null) return "";
    if (s.length() <= n) return s;
    int end = n;
    if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) end--;
    return s.substring(0, end) + "\u2026";
  }

  private ConnectWizard() {}
}
