package com.victorious.bots;

import java.util.Locale;

/**
 * Victorious Framework: the pure rules for "share text to a bot" and the "Ask a bot" text-selection entry
 * ({@code ShareActivity} is the thin Android shell around this class).
 *
 * <p>Only plain text comes in: the shared text and, for a share, its subject. The text is cleaned (control
 * characters and text-direction overrides removed, line breaks normalised), cut at {@link #MAX_DRAFT} characters (the
 * same limit {@link Rules#MAX_INPUT} puts on one message, which sits inside the {@link Rules#MAX_CONTEXT} budget)
 * with a visible notice, and turned into a DRAFT for the composer. Nothing here sends, runs or stores anything:
 * the owner reviews the draft and taps Send.
 *
 * <p>Nothing here logs. The shared text is the owner's data from another app: it is never written to a log, the
 * audit log or the usage ledger.
 */
public final class ShareIn {
  /** Longest draft a share can create: exactly one message's limit. */
  public static final int MAX_DRAFT = Rules.MAX_INPUT;
  /** At most this much of the incoming text is even looked at, so a huge share cannot cost time or memory. */
  public static final int MAX_INTAKE = 200_000;
  public static final int SUBJECT_MAX = 120;
  /** The picker previews at most this many characters. */
  public static final int PREVIEW_MAX = 700;

  /** Action of the intent that opens the chat after a bot is picked. It carries no text and no bot id (see {@link ShareInbox}). */
  public static final String OPEN_ACTION = "com.victorious.bots.SHARE_OPEN";

  /** Where the text came from. The Android shell maps the intent action to one of these. */
  public enum Source { SEND, PROCESS_TEXT, OTHER }

  public enum Format {
    /** Just the text. */
    AS_IS,
    /** "Subject: …" (when there is one), then the text with "> " in front of each line, then room to type. */
    QUOTED
  }

  public enum Status { OK, EMPTY, UNSUPPORTED }

  /** What came in, cleaned. {@code text} is never longer than {@link #MAX_INTAKE}. */
  public static final class Shared {
    public final Status status;
    public final Source source;
    public final String text, subject;
    /** Length of the cleaned text that was looked at (before any cut). */
    public final int chars;
    /** True when the incoming text was longer than {@link #MAX_INTAKE}, so even {@link #chars} is a lower bound. */
    public final boolean intakeCut;

    Shared(Status status, Source source, String text, String subject, int chars, boolean intakeCut) {
      this.status = status;
      this.source = source;
      this.text = text;
      this.subject = subject;
      this.chars = chars;
      this.intakeCut = intakeCut;
    }

    public boolean ok() {
      return status == Status.OK;
    }
  }

  /** A composer draft and what was cut to make it. */
  public static final class Draft {
    public final String text;
    public final boolean cut;
    /** Characters of the cleaned text not included (a lower bound when {@code unknownMore}). */
    public final int omitted;
    public final boolean unknownMore;

    Draft(String text, boolean cut, int omitted, boolean unknownMore) {
      this.text = text;
      this.cut = cut;
      this.omitted = omitted;
      this.unknownMore = unknownMore;
    }
  }

  /**
   * Reads one incoming intent's worth of data. {@code mime} must be text/plain (a share) or text/plain (a text
   * selection); anything else, or an action other than a share or a text selection, is UNSUPPORTED. {@code text} and
   * {@code subject} may be null. The subject is used only for a share.
   */
  public static Shared parse(Source source, String mime, CharSequence text, CharSequence subject) {
    if (source == null || source == Source.OTHER || !isPlainText(mime)) return new Shared(Status.UNSUPPORTED, Source.OTHER, "", "", 0, false);
    String raw;
    try {
      raw = text == null ? "" : text.toString();
    } catch (RuntimeException e) {
      raw = "";
    }
    boolean intakeCut = raw.length() > MAX_INTAKE;
    if (intakeCut) raw = cutAt(raw, MAX_INTAKE);
    String clean = sanitize(raw).trim();
    String subj = "";
    if (source == Source.SEND && subject != null) {
      try {
        subj = oneLine(subject.toString(), SUBJECT_MAX);
      } catch (RuntimeException e) {
        subj = "";
      }
    }
    if (clean.isEmpty()) return new Shared(Status.EMPTY, source, "", subj, 0, false);
    return new Shared(Status.OK, source, clean, subj, clean.length(), intakeCut);
  }

  /** Only a plain-text type is accepted; parameters such as ";charset=utf-8" are fine. */
  public static boolean isPlainText(String mime) {
    if (mime == null) return false;
    String m = mime.trim().toLowerCase(Locale.ROOT);
    int semi = m.indexOf(';');
    if (semi >= 0) m = m.substring(0, semi).trim();
    return m.equals("text/plain");
  }

  /**
   * Removes what must never reach a composer: control characters (except line feed and tab), line and paragraph
   * separators (become a line feed), text-direction overrides and isolates, the byte-order mark, and lone surrogates.
   * Carriage returns are folded into line feeds. A zero-width joiner is kept because emoji need it.
   */
  public static String sanitize(String s) {
    if (s == null) return "";
    StringBuilder b = new StringBuilder(Math.min(s.length(), MAX_INTAKE));
    int n = s.length();
    boolean lastWasCr = false;
    for (int i = 0; i < n; i++) {
      char c = s.charAt(i);
      if (c == '\r') {
        b.append('\n');
        lastWasCr = true;
        continue;
      }
      if (c == '\n' && lastWasCr) {
        lastWasCr = false;
        continue;
      }
      lastWasCr = false;
      if (c == '\n' || c == '\t') {
        b.append(c);
        continue;
      }
      if (c == '\u2028' || c == '\u2029' || c == '\u0085') {
        b.append('\n');
        continue;
      }
      if (Character.isHighSurrogate(c)) {
        if (i + 1 < n && Character.isLowSurrogate(s.charAt(i + 1))) {
          b.append(c).append(s.charAt(i + 1));
          i++;
        }
        continue; // a lone high surrogate is dropped
      }
      if (Character.isLowSurrogate(c)) continue;
      if (Character.isISOControl(c) || isFormatNoise(c)) continue;
      b.append(c);
    }
    return b.toString();
  }

  private static boolean isFormatNoise(char c) {
    return (c >= '\u202A' && c <= '\u202E') // embeddings and overrides
        || (c >= '\u2066' && c <= '\u2069') // isolates
        || c == '\u200E' || c == '\u200F' || c == '\u061C' // direction marks
        || c == '\uFEFF' || c == '\u200B' || c == '\u2060' // BOM, zero-width space, word joiner
        || c == '\uFFFE' || c == '\uFFFF';
  }

  /** Cleaned, single line, at most {@code max} characters (with an ellipsis when cut). */
  public static String oneLine(String s, int max) {
    String t = sanitize(s).replace('\n', ' ').replace('\t', ' ').trim();
    StringBuilder b = new StringBuilder();
    boolean space = false;
    for (int i = 0; i < t.length(); i++) {
      char c = t.charAt(i);
      if (c == ' ') {
        space = true;
        continue;
      }
      if (space && b.length() > 0) b.append(' ');
      space = false;
      b.append(c);
    }
    String out = b.toString();
    if (out.length() <= max) return out;
    return cutAt(out, Math.max(0, max - 1)) + "\u2026";
  }

  /** At most {@code n} UTF-16 units, never ending in half of a surrogate pair. */
  public static String cutAt(String s, int n) {
    if (s == null) return "";
    if (n <= 0) return "";
    if (s.length() <= n) return s;
    int end = n;
    if (Character.isHighSurrogate(s.charAt(end - 1))) end--;
    return s.substring(0, end);
  }

  /** The visible notice put at the end of a draft that had to be cut. */
  public static String notice(int omitted, boolean intakeCut) {
    if (intakeCut && omitted <= 0) return "[VictorBots cut the shared text here: it was much longer than one message can hold, so the rest was not included.]";
    String atLeast = intakeCut ? "at least " : "";
    return "[VictorBots cut the shared text here: " + atLeast + omitted + " more character" + (omitted == 1 && !intakeCut ? " was" : "s were") + " not included.]";
  }

  static String quote(String body) {
    StringBuilder b = new StringBuilder(body.length() + 16);
    for (String line : body.split("\n", -1)) {
      if (b.length() > 0) b.append('\n');
      b.append(line.isEmpty() ? ">" : "> " + line);
    }
    return b.toString();
  }

  /**
   * Builds the composer draft. The result is never longer than {@link #MAX_DRAFT} characters, notice included, so
   * the owner can send it as it is. Quoted drafts end with a blank line so the owner can type below the quote.
   */
  public static Draft compose(Shared s, Format f) {
    if (s == null || !s.ok()) return new Draft("", false, 0, false);
    boolean quoted = f == Format.QUOTED;
    String head = quoted && !s.subject.isEmpty() ? "Subject: " + s.subject + "\n" : "";
    String tail = quoted ? "\n\n" : "";
    int keep = Math.min(s.text.length(), MAX_DRAFT);
    for (int guard = 0; guard < 64; guard++) {
      String body = cutAt(s.text, keep).trim();
      boolean cut = body.length() < s.text.length() || s.intakeCut;
      int omitted = s.chars - body.length();
      String shown = quoted ? quote(body) : body;
      String out = head + shown + (cut ? (quoted ? "\n" : "\n\n") + notice(omitted, s.intakeCut) : "") + tail;
      if (out.length() <= MAX_DRAFT) return new Draft(out, cut, Math.max(0, omitted), s.intakeCut);
      keep = Math.max(0, keep - Math.max(1, out.length() - MAX_DRAFT));
    }
    return new Draft(notice(0, true), true, s.chars, true);
  }

  /** Puts the shared draft after whatever the owner had already typed in that conversation, within the draft limit. */
  public static String mergeDraft(String existing, String shared) {
    String e = existing == null ? "" : existing;
    String s = shared == null ? "" : shared;
    if (e.trim().isEmpty()) return ChatDrafts.bound(s);
    return ChatDrafts.bound(e.replaceAll("\\s+$", "") + "\n\n" + s);
  }

  /** The preview shown in the picker: the start of the draft, cut visibly. */
  public static String preview(String draft) {
    if (draft == null) return "";
    return draft.length() <= PREVIEW_MAX ? draft : cutAt(draft, PREVIEW_MAX) + "\u2026";
  }

  /** What the picker shows for each case. */
  public enum PickerMode { PICK, NO_BOTS }

  public static PickerMode pickerMode(int botCount) {
    return botCount <= 0 ? PickerMode.NO_BOTS : PickerMode.PICK;
  }

  private ShareIn() {}
}
