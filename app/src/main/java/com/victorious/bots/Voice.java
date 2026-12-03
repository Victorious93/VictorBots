package com.victorious.bots;

import java.util.List;

/**
 * Victorious Framework — voice rules (pure Java, no android.*).
 *
 * <p>Dictation uses Android's own recognizer screen ({@code RecognizerIntent}); VictorBots never records audio,
 * holds no {@code RECORD_AUDIO} permission and receives text only. The text lands in the composer for the owner to
 * edit; it is sent only by the normal Send button, through {@code Gateway}, like typed text. Read-aloud uses the
 * platform text-to-speech engine. Both are off until the owner turns them on after reading the disclosure.
 *
 * <p>Nothing here sends, stores or logs spoken or dictated text.
 */
public final class Voice {
  public static final String PREF_DICTATION = "voice.dictation";
  public static final String PREF_READ_ALOUD = "voice.read_aloud";

  /** Most characters of a dictation result kept in the composer in one go. */
  public static final int MAX_DICTATION_CHARS = 2000;
  /** Platform TTS refuses input over {@code TextToSpeech.getMaxSpeechInputLength()} (4000); stay below it. */
  public static final int MAX_SPEECH_CHARS = 3900;

  public static final String DISCLOSURE_DICTATION =
      "Dictation opens your phone's own speech recognizer. VictorBots does not hear or record your voice and only receives the text it returns. "
      + "That recognizer belongs to another app (usually Google's or your phone maker's). Depending on your device and its settings it may send your audio to that company's servers, and VictorBots cannot check whether it does. "
      + "VictorBots asks it to prefer on-device recognition, which is only a request.\n\n"
      + "The text appears in the message box for you to edit. Nothing is sent until you press Send, and then your normal policy and confirmations apply.";

  public static final String DISCLOSURE_READ_ALOUD =
      "Read aloud uses your phone's text-to-speech engine to speak a reply you choose, one reply at a time, only when you tap it. "
      + "Some engines synthesise speech on a server, so the reply text may leave your phone; VictorBots cannot check which kind yours is. "
      + "VictorBots never reads anything aloud by itself.";

  public static boolean dictationOn(KV kv) {
    return kv != null && "1".equals(kv.get(PREF_DICTATION, "0"));
  }

  public static boolean readAloudOn(KV kv) {
    return kv != null && "1".equals(kv.get(PREF_READ_ALOUD, "0"));
  }

  public static void setDictation(KV kv, boolean on) {
    if (kv != null) kv.put(PREF_DICTATION, on ? "1" : "0");
  }

  public static void setReadAloud(KV kv, boolean on) {
    if (kv != null) kv.put(PREF_READ_ALOUD, on ? "1" : "0");
  }

  /**
   * Merges a recognizer result into the owner's current draft. Only the recognizer's best hypothesis (the first
   * non-blank one) is used: alternatives are never concatenated. Control characters are dropped, whitespace is
   * collapsed, and the addition is cut at a word boundary at {@link #MAX_DICTATION_CHARS}. Returns the draft unchanged
   * when there is nothing usable. The result is never sent by this method or by its caller.
   */
  public static String merge(String draft, List<String> results) {
    String base = draft == null ? "" : draft;
    String heard = best(results);
    if (heard.isEmpty()) return base;
    if (base.isEmpty() || Character.isWhitespace(base.charAt(base.length() - 1))) return base + heard;
    return base + " " + heard;
  }

  static String best(List<String> results) {
    if (results == null) return "";
    for (String r : results) {
      String c = clean(r);
      if (!c.isEmpty()) return cut(c, MAX_DICTATION_CHARS);
    }
    return "";
  }

  private static String clean(String s) {
    if (s == null) return "";
    StringBuilder b = new StringBuilder(s.length());
    boolean space = false;
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (Character.isWhitespace(ch) || Character.isISOControl(ch)) {
        space = b.length() > 0;
        continue;
      }
      if (space) b.append(' ');
      space = false;
      b.append(ch);
    }
    return b.toString();
  }

  private static String cut(String s, int max) {
    if (s.length() <= max) return s;
    int end = max;
    if (Character.isHighSurrogate(s.charAt(end - 1))) end--;
    int sp = s.lastIndexOf(' ', end);
    if (sp > max / 2) end = sp;
    return s.substring(0, end).trim();
  }

  /**
   * Turns a bot reply (a small Markdown subset) into text worth speaking: code blocks are replaced by a short spoken
   * note, links keep only their visible words, emphasis and heading marks are dropped, and the result is bounded.
   * Never returns null.
   */
  public static String speakable(String markdown) {
    if (markdown == null) return "";
    String s = markdown.replace("\r", "");
    s = s.replaceAll("(?s)```.*?(```|$)", " (code block omitted) ");
    s = s.replaceAll("`([^`\\n]*)`", "$1");
    s = s.replaceAll("!?\\[([^\\]\\n]*)\\]\\([^)\\n]*\\)", "$1");
    s = s.replaceAll("https?://\\S+", "link");
    s = s.replaceAll("(?m)^\\s{0,3}#{1,6}\\s*", "");
    s = s.replaceAll("(?m)^\\s*[-*+]\\s+", "");
    s = s.replaceAll("\\*{1,3}(?=\\S)", "");
    s = s.replaceAll("(?<=\\S)\\*{1,3}", "");
    s = clean(s.replace('\n', ' '));
    return cut(s, MAX_SPEECH_CHARS);
  }

  private Voice() {}
}
