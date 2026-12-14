package com.victorious.bots;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/**
 * Victorious Framework: chat search. Pure Java: the query terms, the full-text query, the SQL over
 * {@code messages_fts} (schema v9, kept in step by triggers), the snippet with its highlight range, redaction of
 * what is shown, and the time label. The search text is never stored or logged. NEVER RUN on a device in the session
 * that wrote it.
 */
public final class ChatSearch {
  /** Characters of the typed query that are read, words used, shortest word, results shown. */
  public static final int MAX_QUERY = 200, MAX_TERMS = 8, MIN_TERM = 2, LIMIT = 100;
  /** Snippet context before and after the match, in characters. */
  public static final int BEFORE = 50, AFTER = 110;

  private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");

  /** One result row. {@code chatKind} is "dm" or "team". */
  public static final class Hit {
    public long messageId, chatId, botId, created;
    public String chatKind = "dm", where = "", chatTitle = "", who = "";
    public Snippet snippet;
  }

  /** Text to show; {@code start}/{@code end} mark the highlighted match, or -1 when nothing is highlighted. */
  public static final class Snippet {
    public final String text;
    public final int start, end;

    Snippet(String text, int start, int end) {
      this.text = text;
      this.start = start;
      this.end = end;
    }

    public boolean highlighted() {
      return start >= 0 && end > start && end <= text.length();
    }
  }

  /** Search result: the hits (newest first) and whether more matched than {@link #LIMIT}. */
  public static final class Result {
    public final List<Hit> hits = new ArrayList<>();
    public boolean more;
    public List<String> terms = new ArrayList<>();
  }

  /** Lower-case words of at least {@link #MIN_TERM} letters or digits, de-duplicated, at most {@link #MAX_TERMS}. */
  public static List<String> terms(String query) {
    List<String> out = new ArrayList<>();
    if (query == null) return out;
    String q = query.length() > MAX_QUERY ? query.substring(0, MAX_QUERY) : query;
    LinkedHashSet<String> set = new LinkedHashSet<>();
    Matcher m = WORD.matcher(q.toLowerCase(Locale.ROOT));
    while (m.find() && set.size() < MAX_TERMS) if (m.group().length() >= MIN_TERM) set.add(m.group());
    out.addAll(set);
    return out;
  }

  /** FTS4 query: every word as a prefix, all required. Words hold only letters and digits, so no operator gets in. */
  public static String ftsQuery(List<String> terms) {
    StringBuilder b = new StringBuilder();
    for (String t : terms) {
      if (!WORD.matcher(t).matches()) continue;
      if (b.length() > 0) b.append(' ');
      b.append(t).append('*');
    }
    return b.toString();
  }

  /** Only finished user and bot messages; notices, errors, waiting and replaced messages are not searched. */
  public static String sql(boolean oneChat) {
    return "SELECT m.id,m.chat,m.role,m.body,m.created,m.author,c.kind,c.title,c.bot,b.name AS bot_name,a.name AS author_name"
        + " FROM messages m JOIN chats c ON c.id=m.chat LEFT JOIN bots b ON b.id=c.bot LEFT JOIN bots a ON a.id=m.author"
        + " WHERE m.id IN (SELECT docid FROM messages_fts WHERE messages_fts MATCH ?)"
        + " AND m.status='done' AND m.kind!='notice' AND m.role IN ('user','assistant')"
        + (oneChat ? " AND m.chat=?" : "")
        + " ORDER BY m.id DESC LIMIT " + (LIMIT + 1);
  }

  /** Searches all chats ({@code chatId} 0) or one chat. Empty result when the query has no usable word. */
  public static Result search(Db db, String query, long chatId) {
    Result r = new Result();
    r.terms = terms(query);
    String fq = ftsQuery(r.terms);
    if (fq.isEmpty()) return r;
    List<JSONObject> rows = chatId > 0 ? db.rows(sql(true), fq, chatId) : db.rows(sql(false), fq);
    for (int i = 0; i < rows.size(); i++) {
      if (i == LIMIT) {
        r.more = true;
        break;
      }
      r.hits.add(hit(rows.get(i), r.terms));
    }
    return r;
  }

  static Hit hit(JSONObject o, List<String> terms) {
    Hit h = new Hit();
    h.messageId = o.optLong("id");
    h.chatId = o.optLong("chat");
    h.botId = o.optLong("bot");
    h.created = o.optLong("created");
    h.chatKind = o.optString("kind", "dm").equals("team") ? "team" : "dm";
    h.chatTitle = ShareIn.oneLine(o.optString("title"), 60);
    boolean user = o.optString("role").equals("user");
    if (h.chatKind.equals("team")) {
      h.where = (h.chatTitle.isEmpty() ? "Team chat" : h.chatTitle) + " (team)";
      h.who = user ? "You" : ShareIn.oneLine(o.optString("author_name", "Bot"), 80);
    } else {
      h.where = ShareIn.oneLine(o.optString("bot_name", "Bot"), 80);
      h.who = user ? "You" : h.where;
    }
    if (h.who.isEmpty()) h.who = "Bot";
    h.snippet = snippet(o.optString("body"), terms);
    return h;
  }

  /**
   * A one-line window around the first match: up to {@link #BEFORE} characters before and {@link #AFTER} after, cut
   * at spaces, with "…" where text was left out. Credentials are redacted the same way as everywhere else the app
   * shows untrusted text; if the match itself was inside a redacted value, nothing is highlighted.
   */
  public static Snippet snippet(String body, List<String> terms) {
    String flat = flatten(body == null ? "" : body);
    int at = -1, len = 0;
    for (String t : terms) {
      int i = find(flat, t);
      if (i >= 0 && (at < 0 || i < at)) {
        at = i;
        len = t.length();
      }
    }
    int from, to;
    if (at < 0) {
      from = 0;
      to = Math.min(flat.length(), BEFORE + AFTER);
    } else {
      from = Math.max(0, at - BEFORE);
      to = Math.min(flat.length(), at + len + AFTER);
    }
    if (from > 0) {
      int sp = flat.indexOf(' ', from);
      if (sp >= 0 && sp < (at < 0 ? to : at)) from = sp + 1;
    }
    if (to < flat.length()) {
      int sp = flat.lastIndexOf(' ', to);
      if (sp > (at < 0 ? from : at + len)) to = sp;
    }
    String window = (from > 0 ? "\u2026" : "") + flat.substring(from, to) + (to < flat.length() ? "\u2026" : "");
    String shown = Redact.text(window);
    if (at < 0) return new Snippet(shown, -1, -1);
    String word = flat.substring(at, at + len);
    int hs = find(shown, word.toLowerCase(Locale.ROOT));
    if (!shown.equals(window)) {
      // Redaction changed the window: highlight only if the match is still there as typed.
      return hs >= 0 ? new Snippet(shown, hs, hs + len) : new Snippet(shown, -1, -1);
    }
    int s = at - from + (from > 0 ? 1 : 0);
    return new Snippet(shown, s, s + len);
  }

  /** First case-insensitive occurrence of {@code term} at the start of a word, else anywhere, else -1. */
  static int find(String text, String term) {
    if (term.isEmpty()) return -1;
    int any = -1;
    for (int i = 0; i + term.length() <= text.length(); i++) {
      if (!text.regionMatches(true, i, term, 0, term.length())) continue;
      if (i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1))) return i;
      if (any < 0) any = i;
    }
    return any;
  }

  /** Whitespace runs become one space; control and direction characters are dropped. */
  static String flatten(String s) {
    StringBuilder b = new StringBuilder(Math.min(s.length(), 64_000));
    boolean space = false;
    for (int i = 0; i < s.length() && b.length() < 64_000; i++) {
      char c = s.charAt(i);
      if (Character.isWhitespace(c) || c == '\u00a0') {
        space = b.length() > 0;
        continue;
      }
      if (Character.isISOControl(c) || (c >= '\u202a' && c <= '\u202e') || (c >= '\u2066' && c <= '\u2069') || c == '\u200b' || c == '\ufeff') continue;
      if (space) b.append(' ');
      space = false;
      b.append(c);
    }
    return b.toString();
  }

  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);

  /** "Today 2:05 PM", "Yesterday 9:10 AM", "Dec 3" (this year) or "Dec 3, 2025". */
  public static String when(long created, long now, ZoneId zone) {
    ZonedDateTime t = Instant.ofEpochMilli(created).atZone(zone);
    LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), d = t.toLocalDate();
    if (d.equals(today)) return "Today " + TIME.format(t);
    if (d.equals(today.minusDays(1))) return "Yesterday " + TIME.format(t);
    if (d.getYear() == today.getYear() && !d.isAfter(today)) return DAY.format(t);
    return DATE.format(t);
  }

  /** What a screen reader says for one result. */
  public static String spoken(Hit h, String when) {
    return h.where + ", " + h.who + ", " + when + ": " + h.snippet.text + ". Opens the chat at this message.";
  }

  private ChatSearch() {}
}
