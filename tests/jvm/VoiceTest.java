import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** Victorious Framework — voice (roadmap step 10): dictation into the composer, read-aloud, both off by default. */
public final class VoiceTest {
  static final String SRC = "app/src/main/java/com/victorious/bots/";

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  /** Body of a method found by its signature prefix (brace matched), or "" if absent. */
  static String body(String src, String signature) {
    int i = src.indexOf(signature);
    if (i < 0) return "";
    int open = src.indexOf('{', i), depth = 0;
    for (int k = open; k < src.length(); k++) {
      if (src.charAt(k) == '{') depth++;
      else if (src.charAt(k) == '}' && --depth == 0) return src.substring(open, k + 1);
    }
    return "";
  }

  static List<String> l(String... s) {
    return Arrays.asList(s);
  }

  public static void main(String[] a) throws Exception {
    // ---- switches
    Fakes.MemKV kv = new Fakes.MemKV();
    T.check("dictation is off on a fresh install", !Voice.dictationOn(kv));
    T.check("read aloud is off on a fresh install", !Voice.readAloudOn(kv));
    T.check("null settings read as off", !Voice.dictationOn(null) && !Voice.readAloudOn(null));
    Voice.setDictation(kv, true);
    T.check("dictation turns on alone", Voice.dictationOn(kv) && !Voice.readAloudOn(kv));
    Voice.setReadAloud(kv, true);
    T.check("read aloud turns on separately", Voice.readAloudOn(kv));
    Voice.setDictation(kv, false);
    T.check("dictation turns off", !Voice.dictationOn(kv) && Voice.readAloudOn(kv));
    Voice.setDictation(null, true);
    T.check("null settings tolerate a write", true);
    kv.put(Voice.PREF_DICTATION, "garbage");
    T.check("a damaged setting reads as off", !Voice.dictationOn(kv));

    // ---- merge: text goes to the draft, only the best hypothesis, nothing else
    T.eq("dictation into an empty draft", "hello world", Voice.merge("", l("hello world")));
    T.eq("dictation appends after typed text with one space", "Please check hello world", Voice.merge("Please check", l("hello world")));
    T.eq("no doubled space after a trailing space", "Note: hello", Voice.merge("Note: ", l("hello")));
    T.eq("no doubled break after a newline", "Line one\nhello", Voice.merge("Line one\n", l("hello")));
    T.eq("only the first usable hypothesis is used", "first", Voice.merge("", l("first", "second", "third")));
    T.eq("blank hypotheses are skipped", "real", Voice.merge("", l("  ", "", null, "real")));
    T.eq("nothing heard leaves the draft unchanged", "keep me", Voice.merge("keep me", l("", "   ")));
    T.eq("null results leave the draft unchanged", "keep me", Voice.merge("keep me", null));
    T.eq("null draft is treated as empty", "hi", Voice.merge(null, l("hi")));
    T.eq("whitespace and control characters collapse", "a b c", Voice.merge("", l(" a\t\tb \u0000\u0007 c\n")));
    String long1 = "word ";
    StringBuilder big = new StringBuilder();
    while (big.length() < 9000) big.append(long1);
    String merged = Voice.merge("", l(big.toString()));
    T.check("a long result is bounded", merged.length() <= Voice.MAX_DICTATION_CHARS);
    T.check("a long result is cut at a word boundary", merged.endsWith("word") && !merged.endsWith(" "));
    StringBuilder emoji = new StringBuilder();
    while (emoji.length() < 5000) emoji.append("😀");
    String em = Voice.merge("", l(emoji.toString()));
    T.check("a cut never splits a surrogate pair", em.length() <= Voice.MAX_DICTATION_CHARS && !Character.isHighSurrogate(em.charAt(em.length() - 1)));
    T.eq("the draft itself is never trimmed or cut", big.toString(), Voice.merge(big.toString(), l("")));

    // ---- speakable: what read-aloud says
    T.eq("code blocks are not read out", "Try this (code block omitted) then run it.", Voice.speakable("Try this\n```java\nint x = 1;\nSystem.exit(0);\n```\nthen run it."));
    T.check("an unclosed code block is still omitted", Voice.speakable("Before\n```\nrm -rf /").equals("Before (code block omitted)"));
    T.eq("a link keeps only its words", "See the docs here.", Voice.speakable("See the [docs](https://example.com/a?b=c) here."));
    T.eq("a bare address is spoken as 'link'", "Open link now", Voice.speakable("Open https://example.com/very/long/path now"));
    T.eq("headings, bullets and emphasis marks are dropped", "Plan first second bold italic", Voice.speakable("# Plan\n- first\n* second\n**bold** *italic*"));
    T.eq("inline code keeps its words", "Run build now", Voice.speakable("Run `build` now"));
    T.eq("snake_case words are left alone", "set my_var_name to 3", Voice.speakable("set my_var_name to 3"));
    T.eq("null reads as nothing", "", Voice.speakable(null));
    T.eq("only a code block still yields a short note", "(code block omitted)", Voice.speakable("```\nx\n```"));
    StringBuilder reply = new StringBuilder();
    while (reply.length() < 20000) reply.append("sentence ");
    String sp = Voice.speakable(reply.toString());
    T.check("a long reply is bounded below the engine limit", sp.length() <= Voice.MAX_SPEECH_CHARS && Voice.MAX_SPEECH_CHARS < 4000);
    T.check("speakable text never contains a markdown fence or address", !Voice.speakable("```\nhttps://x.y\n```").contains("```") && !Voice.speakable("http://x.y").contains("http"));

    // ---- disclosure wording
    String d = Voice.DISCLOSURE_DICTATION, r = Voice.DISCLOSURE_READ_ALOUD;
    T.check("dictation disclosure says VictorBots does not record", d.contains("does not hear or record"));
    T.check("dictation disclosure names the other app and servers", d.contains("another app") && d.contains("servers"));
    T.check("dictation disclosure says the offline hint is only a request", d.contains("only a request"));
    T.check("dictation disclosure says nothing is sent until Send", d.contains("Nothing is sent until you press Send"));
    T.check("read-aloud disclosure says engines may use a server", r.contains("server"));
    T.check("read-aloud disclosure says it only speaks on a tap", r.contains("only when you tap") && r.contains("never reads anything aloud by itself"));

    // ---- source scans
    String voice = read(SRC + "Voice.java"), io = read(SRC + "VoiceIO.java"), main = read(SRC + "MainActivity.java"), more = read(SRC + "MoreScreens.java");
    String ioc = code(io), mainc = code(main), voicec = code(voice);
    T.check("Voice (the rules) is pure Java: no android import", !voicec.contains("android.") && !voicec.contains("import java.net"));

    // speech APIs live in VoiceIO only
    for (String f : new java.io.File(SRC).list()) {
      if (!f.endsWith(".java") || f.equals("VoiceIO.java")) continue;
      String c = code(read(SRC + f));
      T.check(f + " does not touch speech APIs", !c.contains("RecognizerIntent") && !c.contains("TextToSpeech") && !c.contains("android.speech"));
    }
    T.check("no audio capture anywhere in VoiceIO", !ioc.contains("AudioRecord") && !ioc.contains("MediaRecorder") && !ioc.contains("SpeechRecognizer") && !ioc.contains("RECORD_AUDIO"));
    T.check("VoiceIO has no model, network, database or send access",
        !ioc.contains("Gateway") && !ioc.contains("Provider") && !ioc.contains("java.net") && !ioc.contains("Db") && !ioc.contains("Store") && !ioc.contains("HttpURLConnection") && !ioc.contains("RunnerClient") && !ioc.contains("DcaBridge"));
    T.check("no speech API is reached when the switch is off: dictation", body(ioc, "static Intent dictationIntent").contains("if (!Voice.dictationOn(kv)) return null;") && body(ioc, "static Intent dictationIntent").indexOf("Voice.dictationOn") < body(ioc, "static Intent dictationIntent").indexOf("new Intent("));
    String speak = body(ioc, "boolean speak(");
    T.check("no speech API is reached when the switch is off: read aloud", speak.indexOf("Voice.readAloudOn(kv)") >= 0 && speak.indexOf("Voice.readAloudOn(kv)") < speak.indexOf("new TextToSpeech"));
    T.eq("one text-to-speech engine construction", 1, count(ioc, "new TextToSpeech("));
    T.check("the engine is created lazily, not at launch", !Pattern.compile("TextToSpeech\\s+\\w+\\s*=\\s*new").matcher(ioc).find() && !ioc.contains("static {"));
    T.check("the recognizer is the system screen via RECOGNIZE_SPEECH", ioc.contains("RecognizerIntent.ACTION_RECOGNIZE_SPEECH"));
    T.check("offline is requested and only requested", ioc.contains("EXTRA_PREFER_OFFLINE, true"));

    // dictation result handling never sends
    String onDict = body(mainc, "private void onDictation(");
    T.check("onDictation exists", !onDict.isEmpty());
    T.check("onDictation only edits the draft", onDict.contains("Voice.merge(draft") && onDict.contains("draft = merged"));
    for (String bad : new String[] {"send(", "doSend", "Gateway", "gateway", "plan", "confirm", "Provider", "app.store", "app.db", "startActivity"}) T.check("onDictation does not use " + bad, !onDict.contains(bad));
    String dictate = body(mainc, "private void dictate(boolean team)");
    T.check("dictate asks for a result and nothing else", dictate.contains("startActivityForResult(i, VOICE)") && !dictate.contains("doSend") && !dictate.contains("Gateway"));
    T.check("a missing recognizer is explained, not crashed on", dictate.contains("ActivityNotFoundException") && dictate.contains("No speech recognizer"));
    T.check("the activity result routes VOICE to onDictation", mainc.contains("request == VOICE) onDictation(result, data)"));
    T.check("the mic button exists only while dictation is on", mainc.contains("if (Voice.dictationOn(app.kv)) actions.addView(ui.iconButton(\"🎤\""));
    T.check("the Read aloud chip exists only for finished bot replies while read aloud is on", mainc.contains("if (!user && status.equals(\"done\") && Voice.readAloudOn(app.kv)) row.addView(ui.chip(\"Read aloud\""));
    T.check("nothing starts speech from a render or a result, only the chip", count(mainc, "voice.speak(") == 1 && body(mainc, "void readAloud(").contains("voice.speak("));
    T.check("speech stops when the screen is left and the engine is released on destroy", body(mainc, "protected void onPause()").contains("voice.stop()") && body(mainc, "protected void onDestroy()").contains("voice.release()"));

    // team chats: same switches, same rules, same single speech path
    String team = code(read(SRC + "TeamScreen.java"));
    T.check("team mic button exists only while dictation is on", team.contains("if (Voice.dictationOn(app.kv)) actions.addView(ui.iconButton(\"🎤\""));
    T.check("team Read aloud chip exists only for finished bot replies while read aloud is on", team.contains("if (!user && !notice && status.equals(\"done\") && Voice.readAloudOn(app.kv)) row.addView(ui.chip(\"Read aloud\""));
    T.check("team read aloud goes through the one MainActivity speech path", team.contains("((MainActivity) h.act()).readAloud(raw)") && !team.contains("voice.speak(") && !team.contains("VoiceIO"));
    String dt = body(team, "boolean dictated(");
    T.check("team dictation only edits the team draft", dt.contains("Voice.merge(draft, results)") && dt.contains("draft = merged"));
    for (String bad : new String[] {"startRound", "send(", "Gateway", "app.", "confirm", "Provider"}) T.check("team dictated() does not use " + bad, !dt.contains(bad));
    String onDict2 = body(mainc, "private void onDictation(");
    T.check("a team dictation result goes to the team draft, not the chat draft", onDict2.contains("teamScreen.dictated(VoiceIO.results(data))") && onDict2.indexOf("teamScreen.dictated") < onDict2.indexOf("Voice.merge(draft"));
    T.check("the team flag is cleared on every result and on a missing recognizer", onDict2.indexOf("dictationForTeam = false") >= 0 && body(mainc, "private void dictate(boolean team)").contains("dictationForTeam = false"));
    T.check("team sending is still only the Send button", team.indexOf("app.startRound(chatId, text)") == team.lastIndexOf("app.startRound(chatId, text)") && team.contains("Button send = ui.button(\"Send  ↑\""));

    // owner opt-in screen
    T.check("More lists Voice and routes it", more.contains("{\"voice\", \"Voice\"") && more.contains("case \"voice\": back(body); voice(body); return;"));
    String card = body(code(more), "private void voiceCard(");
    T.check("turning voice on goes through the disclosure confirm", card.contains("ui.confirm(") && card.contains("disclosure") && card.indexOf("ui.confirm(") < card.indexOf("set.accept(true)"));
    T.check("turning voice off needs no confirm", card.contains("set.accept(false)"));
    T.check("both switches default off through the rules", !Voice.dictationOn(new Fakes.MemKV()) && !Voice.readAloudOn(new Fakes.MemKV()));

    // manifest
    String mf = read("app/src/main/AndroidManifest.xml");
    T.check("no microphone permission", !mf.contains("RECORD_AUDIO"));
    T.eq("uses-permission entries unchanged (INTERNET, RECEIVE_BOOT_COMPLETED, POST_NOTIFICATIONS)", 3, count(mf, "<uses-permission"));
    T.check("TTS package visibility is a query, not a permission", mf.contains("android.intent.action.TTS_SERVICE") && mf.indexOf("TTS_SERVICE") > mf.indexOf("<queries>") && mf.indexOf("TTS_SERVICE") < mf.indexOf("</queries>"));
    T.check("no exported component beyond MainActivity, QuickAskTile and the text-only ShareActivity (ShareInTest checks that one)", count(mf, "android:exported=\"true\"") == 3);

    // dictated text is typed text: the one send path is unchanged
    String sendBody = body(mainc, "private void send()");
    T.check("send path still starts from the composer text", !sendBody.isEmpty() && sendBody.contains("composer"));
    T.done();
  }

  static int count(String s, String sub) {
    int n = 0;
    for (int i = s.indexOf(sub); i >= 0; i = s.indexOf(sub, i + sub.length())) n++;
    return n;
  }
}
