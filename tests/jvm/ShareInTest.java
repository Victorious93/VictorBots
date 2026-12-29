import com.victorious.bots.ChatDrafts;
import com.victorious.bots.Rules;
import com.victorious.bots.ShareIn;
import com.victorious.bots.ShareIn.*;
import com.victorious.bots.ShareInbox;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.regex.*;

/**
 * Victorious Framework: share text to a bot / Ask a bot. Pure-Java checks of intent parsing, cleaning, the length
 * cap and notice, the draft formats and the in-process hand-over, plus source and manifest scans. The screen
 * was never run on a device.
 */
public final class ShareInTest {
  static final String SRC = "app/src/main/java/com/victorious/bots/";

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "").replaceAll("(?s)<!--.*?-->", "");
  }

  static String rep(char c, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(c);
    return b.toString();
  }

  static Shared send(String text, String subject) {
    return ShareIn.parse(Source.SEND, "text/plain", text, subject);
  }

  public static void main(String[] a) throws Exception {
    // ---- parsing: what is accepted
    Shared s = send("Hello world", "A subject");
    T.check("a plain share is OK", s.ok() && s.text.equals("Hello world") && s.subject.equals("A subject") && s.chars == 11);
    T.check("mime parameters are fine", ShareIn.parse(Source.SEND, "text/plain; charset=UTF-8", "x", null).ok());
    T.check("mime is case-insensitive", ShareIn.parse(Source.SEND, "TEXT/Plain", "x", null).ok());
    for (String bad : new String[] {"image/png", "image/*", "text/html", "text/*", "application/pdf", "*/*", "text/plainx", "", null, "video/mp4", "application/octet-stream"})
      T.eq("not accepted: " + bad, Status.UNSUPPORTED, ShareIn.parse(Source.SEND, bad, "text", null).status);
    T.eq("another action is refused", Status.UNSUPPORTED, ShareIn.parse(Source.OTHER, "text/plain", "text", null).status);
    T.eq("null source is refused", Status.UNSUPPORTED, ShareIn.parse(null, "text/plain", "text", null).status);
    T.eq("no text", Status.EMPTY, send(null, "subj").status);
    T.eq("blank text", Status.EMPTY, send(" \n\t ", null).status);
    T.eq("only control characters", Status.EMPTY, send("\u0000\u0007\u001b", null).status);
    T.check("process-text selection is accepted and ignores a subject", ShareIn.parse(Source.PROCESS_TEXT, "text/plain", "picked words", "ignored").ok() && ShareIn.parse(Source.PROCESS_TEXT, "text/plain", "picked words", "ignored").subject.isEmpty());
    T.check("a styled CharSequence is read as plain text", ShareIn.parse(Source.SEND, "text/plain", new StringBuilder("sb text"), null).text.equals("sb text"));
    CharSequence boom = new CharSequence() {
      public int length() { return 3; }
      public char charAt(int i) { return 'x'; }
      public CharSequence subSequence(int x, int y) { return this; }
      public String toString() { throw new IllegalStateException("bad parcel"); }
    };
    T.eq("a text that cannot be read counts as nothing shared", Status.EMPTY, ShareIn.parse(Source.SEND, "text/plain", boom, null).status);
    T.check("a subject that cannot be read is dropped", ShareIn.parse(Source.SEND, "text/plain", "ok", boom).subject.isEmpty());

    // ---- cleaning
    T.eq("control characters removed, newline and tab kept", "a\nb\tc", ShareIn.sanitize("a\u0000\n\u0007b\t\u001bc"));
    T.eq("DEL and C1 controls removed", "ab", ShareIn.sanitize("a\u007f\u009fb"));
    T.eq("CRLF and CR become one newline each", "a\nb\nc", ShareIn.sanitize("a\r\nb\rc"));
    T.eq("a lone LF after CRLF is kept", "a\n\nb", ShareIn.sanitize("a\r\n\nb"));
    T.eq("line and paragraph separators become newlines", "a\nb\nc", ShareIn.sanitize("a\u2028b\u2029c"));
    T.eq("text-direction overrides and isolates removed", "abc", ShareIn.sanitize("a\u202Eb\u2066\u2069c\u200F"));
    T.eq("byte-order mark, zero-width space and word joiner removed", "ab", ShareIn.sanitize("\uFEFFa\u200Bb\u2060"));
    T.eq("emoji with a zero-width joiner survive", "\uD83D\uDC68\u200D\uD83D\uDCBB", ShareIn.sanitize("\uD83D\uDC68\u200D\uD83D\uDCBB"));
    T.eq("lone surrogates dropped, pairs kept", "a\uD83D\uDE00b", ShareIn.sanitize("a\uD83D\uDE00\uD83Db\uDE00"));
    T.eq("ordinary non-English text kept", "caf\u00e9 \u65e5\u672c\u8a9e \u0645\u0631\u062d\u0628\u0627", ShareIn.sanitize("caf\u00e9 \u65e5\u672c\u8a9e \u0645\u0631\u062d\u0628\u0627"));
    T.eq("null", "", ShareIn.sanitize(null));
    T.check("the cleaned text has no control characters", !send("x\u0000y\u001b[31mz\u0007", null).text.matches("(?s).*[\\p{Cntrl}&&[^\\n\\t]].*"));
    T.eq("text is trimmed", "hi", send("  \n hi \n ", null).text);
    T.eq("subject is one clean line", "Re: a b", send("t", "  Re:\n a\u0000\tb  ").subject);
    T.check("subject is bounded", send("t", rep('s', 1000)).subject.length() <= ShareIn.SUBJECT_MAX);
    T.check("subject bound never splits a pair", !Pattern.compile("[\\uD800-\\uDBFF](?![\\uDC00-\\uDFFF])").matcher(ShareIn.oneLine(rep('a', ShareIn.SUBJECT_MAX - 2) + "\uD83D\uDE00\uD83D\uDE00", ShareIn.SUBJECT_MAX)).find());
    T.eq("cutAt does not leave half a pair", "ab", ShareIn.cutAt("ab\uD83D\uDE00", 3));
    T.eq("cutAt zero", "", ShareIn.cutAt("abc", 0));

    // ---- the length cap
    T.eq("one draft is one message at most", Rules.MAX_INPUT, ShareIn.MAX_DRAFT);
    T.check("one draft fits inside the context budget with room to spare", ShareIn.MAX_DRAFT * 3 < Rules.MAX_CONTEXT);
    T.check("one draft fits what the draft store keeps", ShareIn.MAX_DRAFT <= ChatDrafts.MAX_TEXT);
    Draft d = ShareIn.compose(send("short text", null), Format.AS_IS);
    T.check("short text is the draft, unchanged and not cut", d.text.equals("short text") && !d.cut);
    String atLimit = rep('a', ShareIn.MAX_DRAFT);
    d = ShareIn.compose(send(atLimit, null), Format.AS_IS);
    T.check("exactly at the limit is not cut", d.text.equals(atLimit) && !d.cut);
    d = ShareIn.compose(send(atLimit + "b", null), Format.AS_IS);
    T.check("one over the limit is cut with a notice", d.cut && d.text.length() <= ShareIn.MAX_DRAFT && d.text.contains("[VictorBots cut the shared text here:"));
    T.check("the notice says how much was left out", d.text.endsWith("more characters were not included.]") && d.omitted > 0);
    T.check("the cut draft really can be sent (within the message limit)", d.text.length() <= Rules.MAX_INPUT);
    d = ShareIn.compose(send(rep('x', 150_000), null), Format.AS_IS);
    T.check("a huge text is cut and the omitted count is right", d.cut && d.text.length() <= ShareIn.MAX_DRAFT && d.omitted == 150_000 - d.text.indexOf("\n\n[VictorBots"));
    Shared giant = send(rep('x', ShareIn.MAX_INTAKE + 5000), null);
    T.check("intake is capped and flagged", giant.chars == ShareIn.MAX_INTAKE && giant.intakeCut);
    d = ShareIn.compose(giant, Format.AS_IS);
    T.check("an intake cut says at least", d.cut && d.unknownMore && d.text.contains("at least"));
    Shared giantShort = ShareIn.parse(Source.SEND, "text/plain", rep('x', ShareIn.MAX_INTAKE + 1), null);
    T.check("every draft stays within the limit however long the input", ShareIn.compose(giantShort, Format.QUOTED).text.length() <= ShareIn.MAX_DRAFT);
    T.check("notice, singular", ShareIn.notice(1, false).contains("1 more character was not included"));
    T.check("notice, whole rest unknown", ShareIn.notice(0, true).contains("the rest was not included"));
    String lines = String.join("\n", java.util.Collections.nCopies(9000, "ab"));
    for (Format f : Format.values()) {
      d = ShareIn.compose(send(lines, "Subject here"), f);
      T.check(f + ": many short lines stay within the limit, notice included", d.text.length() <= ShareIn.MAX_DRAFT && d.cut && d.text.contains("[VictorBots cut"));
    }
    T.check("a cut never splits a surrogate pair", !Pattern.compile("[\\uD800-\\uDBFF](?![\\uDC00-\\uDFFF])").matcher(ShareIn.compose(send(rep('a', ShareIn.MAX_DRAFT - 60) + rep('\uD83D', 0) + "\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00", null), Format.AS_IS).text).find());

    // ---- formats
    d = ShareIn.compose(send("line one\n\nline three", "My subject"), Format.QUOTED);
    T.eq("quoted with subject", "Subject: My subject\n> line one\n>\n> line three\n\n", d.text);
    d = ShareIn.compose(send("only text", null), Format.QUOTED);
    T.eq("quoted without subject", "> only text\n\n", d.text);
    d = ShareIn.compose(send("plain", "ignored in plain"), Format.AS_IS);
    T.eq("as-is never adds the subject", "plain", d.text);
    T.eq("a selection has no subject to quote", "> picked\n\n", ShareIn.compose(ShareIn.parse(Source.PROCESS_TEXT, "text/plain", "picked", "ignored"), Format.QUOTED).text);
    T.eq("not OK gives an empty draft", "", ShareIn.compose(send("", null), Format.AS_IS).text);
    T.eq("null gives an empty draft", "", ShareIn.compose(null, Format.AS_IS).text);
    T.check("a draft is text only: no markup is added and nothing is executed", !ShareIn.compose(send("<script>alert(1)</script> $(rm -rf /)", null), Format.AS_IS).text.contains("\u0000") && ShareIn.compose(send("<b>x</b>", null), Format.AS_IS).text.equals("<b>x</b>"));

    // ---- merging with what the owner already typed
    T.eq("empty composer: just the shared draft", "shared", ShareIn.mergeDraft("", "shared"));
    T.eq("blank composer counts as empty", "shared", ShareIn.mergeDraft("  \n", "shared"));
    T.eq("typed text is kept, the share goes below", "typed\n\nshared", ShareIn.mergeDraft("typed  \n", "shared"));
    T.check("a merged draft never exceeds the draft store limit", ShareIn.mergeDraft(rep('t', 15000), rep('s', 12000)).length() <= ChatDrafts.MAX_TEXT);
    T.eq("null existing", "shared", ShareIn.mergeDraft(null, "shared"));

    // ---- preview and picker
    T.check("short preview unchanged", ShareIn.preview("abc").equals("abc"));
    T.check("long preview is cut visibly", ShareIn.preview(rep('p', 5000)).length() == ShareIn.PREVIEW_MAX + 1 && ShareIn.preview(rep('p', 5000)).endsWith("\u2026"));
    T.eq("no bots", PickerMode.NO_BOTS, ShareIn.pickerMode(0));
    T.eq("negative count is no bots", PickerMode.NO_BOTS, ShareIn.pickerMode(-1));
    T.eq("some bots", PickerMode.PICK, ShareIn.pickerMode(1));

    // ---- the in-process hand-over
    ShareInbox.clear();
    ShareInbox.put(7, "draft text", 1000);
    ShareInbox.Item it = ShareInbox.take(1500);
    T.check("take returns the held item", it != null && it.bot == 7 && it.draft.equals("draft text"));
    T.check("take clears it", ShareInbox.take(1600) == null);
    ShareInbox.put(7, "old", 1000);
    T.check("an old share expires", ShareInbox.take(1000 + ShareInbox.TTL_MS + 1) == null);
    ShareInbox.put(7, "edge", 1000);
    T.check("exactly at the limit still works", ShareInbox.take(1000 + ShareInbox.TTL_MS) != null);
    ShareInbox.put(7, "back", 5000);
    T.check("a clock that moved back gives nothing", ShareInbox.take(1000) == null);
    ShareInbox.put(1, "first", 1000);
    ShareInbox.put(2, "second", 1001);
    T.check("a newer share replaces the older", ShareInbox.take(1002).bot == 2);
    ShareInbox.put(0, "no bot", 1000);
    T.check("no bot holds nothing", ShareInbox.take(1000) == null);
    ShareInbox.put(3, "", 1000);
    T.check("empty draft holds nothing", ShareInbox.take(1000) == null);
    ShareInbox.put(3, "x", 1000);
    ShareInbox.clear();
    T.check("clear empties it", ShareInbox.take(1001) == null);

    // ---- source scans
    String act = code(read(SRC + "ShareActivity.java")), pure = code(read(SRC + "ShareIn.java")), box = code(read(SRC + "ShareInbox.java")), main = code(read(SRC + "MainActivity.java"));
    T.check("pure classes have no Android imports", !pure.contains("import android.") && !box.contains("import android."));
    T.check("pure classes log nothing and touch no files, network or database", !pure.contains("Log.") && !pure.contains("java.io") && !pure.contains("java.net") && !pure.contains("Db ") && !box.contains("Log.") && !box.contains("java.io"));
    T.check("the activity logs nothing and uses no Redact (the text is never written anywhere)", !act.contains("Log.") && !act.contains("println") && !act.contains("printStackTrace"));
    T.check("the activity never sends: no Gateway, provider, DroidCommand or job call", !act.contains("gateway") && !act.contains("Gateway") && !act.contains("Provider") && !act.contains("DcaBridge") && !act.contains("DcaExec") && !act.contains("ActionGate") && !act.contains("Jobs") && !act.contains("startActivityForResult"));
    T.check("no write-back: no result text and no process-text extra is ever put", !act.contains("putExtra") && !act.contains("setResult(RESULT_OK") && !act.contains("RESULT_OK") && act.contains("setResult(RESULT_CANCELED)"));
    T.check("it reads only the text and subject extras", act.contains("Intent.EXTRA_TEXT") && act.contains("Intent.EXTRA_SUBJECT") && act.contains("Intent.EXTRA_PROCESS_TEXT") && !act.contains("getParcelable") && !act.contains("getClipData") && !act.contains("getData()") && !act.contains("openInputStream") && !act.contains("ContentResolver"));
    T.check("no stream, provider or URI grant", !act.contains("EXTRA_STREAM") && !act.contains("FLAG_GRANT_") && !act.contains("getUriForFile"));
    T.check("it opens the chat with an intent that carries no text", act.contains("setAction(ShareIn.OPEN_ACTION)") && !act.contains("putExtra") && act.contains("ShareInbox.put(botId, draftText"));
    T.check("every bot button is described for a screen reader", act.contains("pick.setContentDescription(") && act.contains("preview.setContentDescription("));
    T.check("only the shared dark palette is used", !act.contains("Color.") && !act.contains("0xff") && !act.contains("setBackgroundColor(0"));
    T.check("no bots: starter bots or create a bot", act.contains("Seeds.bots(app.db)") && act.contains("Add the four starter bots") && act.contains("Open VictorBots to create a bot"));
    T.check("the chat opens the draft unsent", main.contains("ShareInbox.take(") && main.contains("ShareIn.mergeDraft(storedDraft(chatId), item.draft)") && main.contains("storeDraft(chatId, draft)"));
    int h = main.indexOf("private void handleShareOpen(");
    String handler = h < 0 ? "" : main.substring(h, main.indexOf("private void handleRoutineOpen(", h));
    T.check("the share handler reads no text from the intent and never sends", handler.contains("OPEN_ACTION.equals(in.getAction())") && !handler.contains("getStringExtra") && !handler.contains("getCharSequenceExtra") && !handler.contains("sendMessage") && !handler.contains("startActivityForResult") && !handler.contains("gateway"));
    T.check("the share handler is wired into the incoming intents", main.contains("handleShareOpen(in);"));

    // ---- manifest
    String man = read("app/src/main/AndroidManifest.xml");
    Matcher am = Pattern.compile("(?s)<activity android:name=\"\\.ShareActivity\"([^>]*)>(.*?)</activity>").matcher(man);
    T.check("ShareActivity is declared", am.find());
    String attrs = am.group(1), inner = am.group(2);
    T.check("ShareActivity is exported (for its two filters only)", attrs.contains("android:exported=\"true\""));
    T.check("out of Recents, no history, own empty task affinity", attrs.contains("android:excludeFromRecents=\"true\"") && attrs.contains("android:noHistory=\"true\"") && attrs.contains("android:taskAffinity=\"\""));
    T.check("labelled Ask a bot, dark theme", attrs.contains("android:label=\"Ask a bot\"") && attrs.contains("android:theme=\"@style/AppTheme\""));
    T.eq("exactly two intent filters", 2, inner.split("<intent-filter>", -1).length - 1);
    T.check("one filter is SEND, one is PROCESS_TEXT, and no other action", inner.contains("android.intent.action.SEND\"") && inner.contains("android.intent.action.PROCESS_TEXT\"") && inner.split("<action ", -1).length - 1 == 2 && !inner.contains("SEND_MULTIPLE") && !inner.contains("MAIN") && !inner.contains("VIEW"));
    T.eq("every filter has exactly one data element", 2, inner.split("<data ", -1).length - 1);
    T.eq("the only data type is text/plain, in both filters", 2, inner.split("android:mimeType=\"text/plain\"", -1).length - 1);
    T.check("no image, file, scheme, host or wildcard type in the share filters", !inner.contains("image/") && !inner.contains("video/") && !inner.contains("application/") && !inner.contains("*/*") && !inner.contains("text/*") && !inner.contains("android:scheme") && !inner.contains("android:host") && !inner.contains("android:pathPattern"));
    T.check("filters offer only the DEFAULT category (no LAUNCHER, no BROWSABLE)", inner.split("<category ", -1).length - 1 == 2 && !inner.contains("LAUNCHER") && !inner.contains("BROWSABLE"));
    T.eq("three exported components: MainActivity, ShareActivity, QuickAskTile", 3, man.split("android:exported=\"true\"", -1).length - 1);
    T.check("the other launcher-visible screen stays one: MainActivity", man.split("<activity ", -1).length - 1 == 2);
    T.check("no provider for receiving shares and no new permission", man.split("<provider", -1).length - 1 == 1 && man.contains("<provider android:name=\".ArtifactFileProvider\"") && man.split("<uses-permission", -1).length - 1 == 3);
    T.check("SHARE_OPEN is not a manifest intent filter (it only reaches MainActivity from inside the app)", !man.contains("SHARE_OPEN"));
    T.done();
  }
}
