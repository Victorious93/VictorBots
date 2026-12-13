package com.victorious.bots;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keeps credentials out of anything shown, logged, stored in job logs or exported. */
public final class Redact {
  private static final Pattern BEARER = Pattern.compile("(?i)((?:authorization:?\\s*(?:(?:bearer|basic)\\s+)?)|(?:bearer\\s+))[A-Za-z0-9._~+/=-]{6,}");
  private static final Pattern KEYLIKE = Pattern.compile("\\b(sk|pk|rk|key|tok|ghp|gho|ghs|xox[bap])[-_][A-Za-z0-9_-]{8,}");
  // The longer "secret key" names come first: SECRET_KEY, SECRET_KEY_BASE, AWS_SECRET_ACCESS_KEY, secretAccessKey.
  // A version or number suffix is part of the name: TOKEN_SECRET_V2, API_KEY_2, password2. Other suffixes
  // are not, so token_count and secret_name keep their values.
  private static final String KEYS =
      "(?:api[_-]?key|token|secret(?:[_-]?access)?[_-]?key(?:[_-]?base)?|secret|password|passwd)(?:[_-]?v?[0-9]{1,4})?";
  private static final Pattern KV =
      Pattern.compile("(?i)(" + KEYS + ")\\s*[=:]\\s*[^\\s\"',;]{4,}");

  // Quoted and JSON-style values, spaces and escaped quotes included. The quotes stay, so redacted
  // JSON still parses. An unterminated quote is redacted to the end of its line. The loops are
  // possessive: a backtracking alternation overflows the stack on long values.
  private static final String QUOTED_KEY = "(?i)((?:" + KEYS + ")[\"']?[ \\t]*[=:][ \\t]*)";
  private static final Pattern KV_DOUBLE =
      Pattern.compile(QUOTED_KEY + "\"(?=[^\"\r\n])[^\"\\\\\r\n]*+(?:\\\\.[^\"\\\\\r\n]*+)*+(?:\"|\\\\(?![^\r\n]))?");
  private static final Pattern KV_SINGLE =
      Pattern.compile(QUOTED_KEY + "'(?=[^'\r\n])[^'\\\\\r\n]*+(?:\\\\.[^'\\\\\r\n]*+)*+(?:'|\\\\(?![^\r\n]))?");

  // The start of a longer key name (client_secret, AWS_SECRET_ACCESS_KEY, TOKEN_SECRET_V2). Bounded, so it
  // cannot make a long line slow.
  private static final String PREFIX = "[A-Za-z0-9_-]{0,64}?";

  // A bare JSON number after a quoted secret key: {"password": 12345678} -> {"password": [redacted]}.
  // Only the number is replaced. The key must be quoted, so unquoted "password: 123" keeps the
  // existing unquoted rule and its 4-character floor.
  private static final Pattern KV_NUMBER =
      Pattern.compile("(?i)([\"']" + PREFIX + "(?:" + KEYS + ")\\\\?[\"'][ \\t]*[=:][ \\t]*)(-?+\\d++(?:\\.\\d++)?+(?:[eE][+-]?+\\d++)?+)(?![\\w.])");

  // A bare word after a quoted secret key: {"password": hunter2hunter2} -> {"password": [redacted]}.
  // The key and separator stay, and so do closing brackets and any punctuation after the value.
  // JSON literals (true, false, null) and values under 4 characters are left alone. One greedy
  // character class with nothing after it, so there is no backtracking. No possessive or atomic
  // constructs are needed, so ICU on Android reads it the same way.
  private static final Pattern KV_BARE =
      Pattern.compile("(?i)([\"']" + PREFIX + "(?:" + KEYS + ")\\\\?[\"'][ \\t]*[=:][ \\t]*)(?!\\[redacted\\])([^\\s\"',;]{4,})");

  // Whole private-key blocks, as the PC runner already does. A BEGIN marker without an END marker
  // is left alone rather than redacting the rest of the text.
  // Matched by a forward scan rather than a lazy ".*?" regex, which rescans the rest of the text
  // for every BEGIN marker that has no END marker (quadratic on long logs).
  private static final Pattern PEM_BEGIN = Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----");
  private static final Pattern PEM_END = Pattern.compile("-----END [A-Z ]*PRIVATE KEY-----");

  public static String text(String s, String... known) {
    if (s == null) return "";
    String out = s;
    for (String k : known) if (k != null && k.length() >= 4) out = out.replace(k, "[redacted]");
    out = pem(out);
    out = BEARER.matcher(out).replaceAll("$1 [redacted]");
    out = KV_DOUBLE.matcher(out).replaceAll("$1\"[redacted]\"");
    out = KV_SINGLE.matcher(out).replaceAll("$1'[redacted]'");
    out = escapedJson(out);
    out = numbers(out);
    out = bareWords(out);
    out = KV.matcher(out).replaceAll("$1=[redacted]");
    out = KEYLIKE.matcher(out).replaceAll("[redacted]");
    return out;
  }

  private static String pem(String s) {
    if (s.indexOf("-----BEGIN ") < 0) return s;
    Matcher b = PEM_BEGIN.matcher(s);
    Matcher e = PEM_END.matcher(s);
    StringBuilder out = null;
    int copied = 0, from = 0;
    while (b.find(from)) {
      if (!e.find(b.end())) break; // no END after this BEGIN, so none after any later BEGIN either
      if (out == null) out = new StringBuilder();
      out.append(s, copied, b.start()).append("[redacted private key]");
      copied = e.end();
      from = e.end();
    }
    return out == null ? s : out.append(s, copied, s.length()).toString();
  }

  private static String numbers(String s) {
    Matcher m = KV_NUMBER.matcher(s);
    StringBuffer b = null;
    while (m.find()) {
      if (m.group(2).length() < 4) continue; // same floor as unquoted values
      if (b == null) b = new StringBuffer();
      m.appendReplacement(b, "");
      b.append(m.group(1)).append("[redacted]");
    }
    if (b == null) return s;
    m.appendTail(b);
    return b.toString();
  }

  private static String bareWords(String s) {
    Matcher m = KV_BARE.matcher(s);
    StringBuffer b = null;
    while (m.find()) {
      String v = m.group(2);
      int end = v.length();
      while (end > 0 && (v.charAt(end - 1) == '}' || v.charAt(end - 1) == ']' || v.charAt(end - 1) == ')')) end--;
      String core = v.substring(0, end);
      if (core.length() < 4) continue; // same floor as unquoted values
      if (core.equalsIgnoreCase("true") || core.equalsIgnoreCase("false") || core.equalsIgnoreCase("null")) continue;
      if (b == null) b = new StringBuffer();
      m.appendReplacement(b, "");
      b.append(m.group(1)).append("[redacted]").append(v, end, v.length());
    }
    if (b == null) return s;
    m.appendTail(b);
    return b.toString();
  }

  /**
   * JSON nested one level inside another JSON string: {\"token\": \"abcd1234\"}. Only that one
   * escaping level is handled. A plain scan, not a regex, so long values cannot overflow the stack.
   * The escaped quotes stay. An unterminated value is redacted to the end of its line; an empty one
   * is left, as for plain quoted values.
   */
  private static String escapedJson(String s) {
    if (s.indexOf("\\\"") < 0) return s;
    Matcher word = SECRET_WORD.matcher(s);
    StringBuilder b = null;
    int copied = 0;
    int i = 0;
    while (i < s.length()) {
      int keyEnd = secretWordEnd(word, s, i);
      if (keyEnd < 0) { i++; continue; }
      int p = escapedQuote(s, keyEnd);          // optional \" after the key
      if (p < 0) p = keyEnd;
      while (p < s.length() && (s.charAt(p) == ' ' || s.charAt(p) == '\t')) p++;
      if (p >= s.length() || (s.charAt(p) != ':' && s.charAt(p) != '=')) { i = keyEnd; continue; }
      p++;
      while (p < s.length() && (s.charAt(p) == ' ' || s.charAt(p) == '\t')) p++;
      int v = escapedQuote(s, p);               // opening \" of the value
      if (v < 0) { i = keyEnd; continue; }
      // Walk the value. Inside one escaping level, \" closes it; \\\" is an escaped quote in the
      // value; \\\\ is an escaped backslash. Any other backslash run before a quote ends the
      // enclosing string, so stop before that quote.
      int j = v;
      int end = -1, close = -1;
      while (j < s.length()) {
        char c = s.charAt(j);
        if (c == '\r' || c == '\n') { end = j; close = j; break; }
        if (c == '"') { end = j; close = j; break; }
        if (c != '\\') { j++; continue; }
        int k = j;
        while (k < s.length() && s.charAt(k) == '\\') k++;
        int run = k - j;
        boolean quote = k < s.length() && s.charAt(k) == '"';
        if (!quote) { j = k; continue; }
        int mod = run % 4;
        if (mod == 1) { end = k - 1; close = k + 1; break; }   // \" closes the value
        if (mod == 3) { j = k + 1; continue; }                  // escaped quote inside the value
        end = k; close = k; break;                              // even run: the quote is not escaped, it ends the enclosing string
      }
      if (end < 0) { end = s.length(); close = s.length(); }
      if (end == v) { i = v; continue; }        // empty value
      if (b == null) b = new StringBuilder();
      b.append(s, copied, v).append("[redacted]");
      copied = end;
      i = close;
    }
    if (b == null) return s;
    return b.append(s, copied, s.length()).toString();
  }

  private static final Pattern SECRET_WORD = Pattern.compile("(?i)(?:" + KEYS + ")");

  /** If a secret key word starts at i and is not continued by a longer word, returns its end, else -1. */
  private static int secretWordEnd(Matcher word, String s, int i) {
    if (!word.region(i, s.length()).lookingAt()) return -1;
    int e = word.end();
    return e < s.length() && isWord(s.charAt(e)) ? -1 : e;
  }

  private static boolean isWord(char c) {
    return c == '_' || c == '-' || (c < 128 && Character.isLetterOrDigit(c));
  }

  /** If a single backslash followed by a quote starts at p, returns the index after the quote, else -1. */
  private static int escapedQuote(String s, int p) {
    if (p + 1 < s.length() && s.charAt(p) == '\\' && s.charAt(p + 1) == '"' && (p == 0 || s.charAt(p - 1) != '\\')) return p + 2;
    return -1;
  }

  public static String snippet(String s, int max, String... known) {
    String r = text(s, known).replaceAll("\\s+", " ").trim();
    return r.length() > max ? r.substring(0, max) + "…" : r;
  }

  private Redact() {}
}
