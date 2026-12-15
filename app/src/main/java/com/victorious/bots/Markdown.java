package com.victorious.bots;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A small, dependency-free Markdown subset for model replies: paragraphs, headings (shown bold), bold, italic,
 * strikethrough, inline code, fenced code blocks, bullet, numbered and task lists, block quotes, rules, pipe tables,
 * LaTeX maths (shown as Unicode by {@link MathText}), and http/https links. Pure Java so it is unit-tested
 * on the JVM. It never produces HTML and never decides to open anything: a link is only data ({@link Span#url})
 * and the UI opens it on tap after showing the exact address.
 *
 * <p>Parsing is total: any input, including unclosed markers and fences (a streamed reply stops mid-construct),
 * yields blocks. Unrecognised syntax stays literal text. Work is bounded so hostile input cannot stall the UI.
 */
public final class Markdown {
  public static final int BOLD = 1, ITALIC = 2, CODE = 4, STRIKE = 8, MATH = 16;
  public static final int MAX_TABLE_ROWS = 60, MAX_TABLE_COLUMNS = 12, MAX_MATH = 2000;
  /** Column alignment in a table. */
  public static final int LEFT = 0, CENTER = 1, RIGHT = 2;
  public static final int MAX_URL = 2000;
  private static final int MAX_DEPTH = 6;
  private static final int MAX_TEXT = 400_000;
  private static final int SCAN_BUDGET_PER_BLOCK = 200_000;

  /** A run of text with one style and, for links, a validated absolute http/https address. */
  public static final class Span {
    public final String text;
    public final int style;
    public final String url;
    /** True when the visible link text looks like a different web address than the one it opens. */
    public final boolean mismatch;

    Span(String text, int style, String url, boolean mismatch) {
      this.text = text;
      this.style = style;
      this.url = url;
      this.mismatch = mismatch;
    }

    public boolean isLink() {
      return url != null;
    }
  }

  public enum Type {
    PARAGRAPH,
    HEADING,
    BULLET,
    NUMBERED,
    CODE_BLOCK,
    QUOTE,
    RULE,
    TABLE,
    /** Display maths: {@link Block#spans} holds the readable text, {@link Block#code} the original LaTeX. */
    MATH
  }

  public static final class Block {
    public final Type type;
    /** Inline content (empty for code blocks). */
    public final List<Span> spans;
    /** Raw code for CODE_BLOCK; otherwise empty. */
    public final String code;
    /** Info string after the opening fence (language hint, display only). */
    public final String lang;
    /** Nesting depth for list items, 0-based. */
    public final int depth;
    /** The number shown for NUMBERED items. */
    public final int number;
    /** True when a fence was still open at the end of the text (for example a reply cut off mid-stream). */
    public final boolean open;

    /** Task list items: -1 for an ordinary item, 0 for "[ ]", 1 for "[x]". Display only. */
    public final int task;
    /** TABLE rows (row 0 is the header), each a list of cells, each a list of spans. Empty otherwise. */
    public final List<List<List<Span>>> rows;
    /** TABLE column alignments ({@link #LEFT}, {@link #CENTER}, {@link #RIGHT}). */
    public final int[] align;
    /** TABLE rows left out over {@link #MAX_TABLE_ROWS}. */
    public final int moreRows;

    Block(Type type, List<Span> spans, String code, String lang, int depth, int number, boolean open) {
      this(type, spans, code, lang, depth, number, open, -1, new ArrayList<List<List<Span>>>(), new int[0], 0);
    }

    Block(Type type, List<Span> spans, String code, String lang, int depth, int number, boolean open, int task, List<List<List<Span>>> rows, int[] align, int moreRows) {
      this.type = type;
      this.spans = spans;
      this.code = code;
      this.lang = lang;
      this.depth = depth;
      this.number = number;
      this.open = open;
      this.task = task;
      this.rows = rows;
      this.align = align;
      this.moreRows = moreRows;
    }

    /** Plain text of the block, without markup, for copying a single block or measuring. */
    public String plain() {
      if (type == Type.CODE_BLOCK || type == Type.MATH) return code;
      if (type == Type.TABLE) {
        StringBuilder t = new StringBuilder();
        for (List<List<Span>> row : rows) {
          if (t.length() > 0) t.append('\n');
          for (int c = 0; c < row.size(); c++) {
            if (c > 0) t.append(" | ");
            for (Span s : row.get(c)) t.append(s.text);
          }
        }
        return t.toString();
      }
      StringBuilder b = new StringBuilder();
      for (Span s : spans) b.append(s.text);
      return b.toString();
    }
  }

  /**
   * Finished bot replies may be rendered as Markdown. The owner's messages, system notices,
   * failures and in-flight (streaming) text stay plain, as they did in the original chat-polish work.
   */
  public static boolean renderable(String role, String status, String kind) {
    if (role == null || status == null) return false;
    if (!"done".equals(status)) return false;
    if ("user".equals(role) || "system".equals(role)) return false;
    String k = kind == null || kind.isEmpty() ? "text" : kind;
    return "text".equals(k);
  }

  // ------------------------------------------------------------------ blocks

  public static List<Block> parse(String input) {
    List<Block> out = new ArrayList<>();
    if (input == null || input.isEmpty()) return out;
    String text = input.length() > MAX_TEXT ? input.substring(0, MAX_TEXT) : input;
    String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
    List<String> para = new ArrayList<>();
    int i = 0;
    while (i < lines.length) {
      String line = lines[i];
      String fence = fenceOf(line);
      if (fence != null) {
        flush(para, out);
        String lang = line.trim().substring(fence.length()).trim();
        if (lang.length() > 32) lang = lang.substring(0, 32);
        StringBuilder code = new StringBuilder();
        boolean closed = false, first = true;
        i++;
        while (i < lines.length) {
          if (closesFence(lines[i], fence)) {
            closed = true;
            i++;
            break;
          }
          if (!first) code.append('\n');
          first = false;
          code.append(lines[i]);
          i++;
        }
        out.add(new Block(Type.CODE_BLOCK, new ArrayList<Span>(), code.toString(), lang, 0, 0, !closed));
        continue;
      }
      if (line.trim().isEmpty()) {
        flush(para, out);
        i++;
        continue;
      }
      MathBlock mb = mathBlock(lines, i);
      if (mb != null) {
        flush(para, out);
        List<Span> shown = new ArrayList<>();
        shown.add(new Span(MathText.toUnicode(mb.latex), MATH, null, false));
        out.add(new Block(Type.MATH, shown, mb.latex, "", 0, 0, !mb.closed));
        i = mb.next;
        continue;
      }
      if (isRule(line)) {
        flush(para, out);
        out.add(new Block(Type.RULE, new ArrayList<Span>(), "", "", 0, 0, false));
        i++;
        continue;
      }
      if (i + 1 < lines.length && line.indexOf('|') >= 0) {
        int[] align = separator(lines[i + 1]);
        List<String> head = cells(line);
        if (align != null && head.size() == align.length && head.size() >= 2) {
          flush(para, out);
          i = table(lines, i, head, align, out);
          continue;
        }
      }
      if (quoteBody(line) != null) {
        flush(para, out);
        StringBuilder q = new StringBuilder();
        while (i < lines.length && quoteBody(lines[i]) != null) {
          if (q.length() > 0) q.append('\n');
          q.append(quoteBody(lines[i]));
          i++;
        }
        out.add(new Block(Type.QUOTE, inline(q.toString(), 0), "", "", 0, 0, false));
        continue;
      }
      int hashes = headingLevel(line);
      if (hashes > 0) {
        flush(para, out);
        String body = line.trim().substring(hashes).trim();
        out.add(new Block(Type.HEADING, inline(body, BOLD), "", "", 0, 0, false));
        i++;
        continue;
      }
      ListItem li = listItem(line);
      if (li != null) {
        flush(para, out);
        int task = -1;
        String body = li.body;
        if (!li.numbered && body.length() >= 3 && body.charAt(0) == '[' && body.charAt(2) == ']' && (body.length() == 3 || body.charAt(3) == ' ')) {
          char m = body.charAt(1);
          if (m == ' ' || m == 'x' || m == 'X') {
            task = m == ' ' ? 0 : 1;
            body = body.substring(3).trim();
          }
        }
        out.add(new Block(li.numbered ? Type.NUMBERED : Type.BULLET, inline(body, 0), "", "", li.depth, li.number, false, task, new ArrayList<List<List<Span>>>(), new int[0], 0));
        i++;
        continue;
      }
      para.add(line);
      i++;
    }
    flush(para, out);
    return out;
  }

  private static void flush(List<String> para, List<Block> out) {
    if (para.isEmpty()) return;
    StringBuilder b = new StringBuilder();
    for (int k = 0; k < para.size(); k++) {
      if (k > 0) b.append('\n');
      b.append(para.get(k));
    }
    para.clear();
    out.add(new Block(Type.PARAGRAPH, inline(b.toString(), 0), "", "", 0, 0, false));
  }

  private static final class MathBlock {
    String latex;
    int next;
    boolean closed;
  }

  /** "$$ ... $$" or "\\[ ... \\]" starting a line, on one line or across lines (at most 40). */
  private static MathBlock mathBlock(String[] lines, int i) {
    String t = lines[i].trim();
    String open = t.startsWith("$$") ? "$$" : t.startsWith("\\[") ? "\\[" : null;
    if (open == null) return null;
    String close = open.equals("$$") ? "$$" : "\\]";
    String rest = t.substring(2);
    MathBlock m = new MathBlock();
    int end = rest.indexOf(close);
    if (end >= 0) {
      if (!rest.substring(end + 2).trim().isEmpty()) return null; // text after the closer: not a display block
      m.latex = rest.substring(0, end).trim();
      m.next = i + 1;
      m.closed = true;
      return m.latex.isEmpty() || m.latex.length() > MAX_MATH ? null : m;
    }
    StringBuilder b = new StringBuilder(rest.trim());
    int k = i + 1;
    while (k < lines.length && k - i <= 40) {
      String l = lines[k].trim();
      int c = l.indexOf(close);
      if (c >= 0) {
        if (!l.substring(c + 2).trim().isEmpty()) return null;
        if (b.length() > 0 && c > 0) b.append('\n');
        b.append(l, 0, c);
        m.latex = b.toString().trim();
        m.next = k + 1;
        m.closed = true;
        return m.latex.length() > MAX_MATH ? null : m;
      }
      if (b.length() > 0) b.append('\n');
      b.append(l);
      k++;
    }
    return null; // never closed: left as text
  }

  private static boolean isRule(String line) {
    String t = line.trim();
    if (t.length() < 3) return false;
    char c = t.charAt(0);
    if (c != '-' && c != '*' && c != '_') return false;
    int count = 0;
    for (int k = 0; k < t.length(); k++) {
      char x = t.charAt(k);
      if (x == c) count++;
      else if (x != ' ') return false;
    }
    return count >= 3;
  }

  /** The text of a "> quote" line, or null. */
  private static String quoteBody(String line) {
    String t = line.trim();
    if (!t.startsWith(">")) return null;
    String b = t.substring(1);
    while (b.startsWith(">")) b = b.substring(1); // nested quotes are shown as one level
    return b.startsWith(" ") ? b.substring(1) : b;
  }

  /** Splits a pipe-table row into trimmed cells; a "\\|" stays inside its cell. */
  static List<String> cells(String line) {
    String t = line.trim();
    if (t.startsWith("|")) t = t.substring(1);
    if (t.endsWith("|") && !t.endsWith("\\|")) t = t.substring(0, t.length() - 1);
    List<String> out = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    boolean code = false;
    for (int k = 0; k < t.length() && out.size() < MAX_TABLE_COLUMNS + 1; k++) {
      char c = t.charAt(k);
      if (c == '\\' && k + 1 < t.length() && t.charAt(k + 1) == '|') {
        cur.append('|');
        k++;
        continue;
      }
      if (c == '`') code = !code;
      if (c == '|' && !code) {
        out.add(cur.toString().trim());
        cur.setLength(0);
        continue;
      }
      cur.append(c);
    }
    out.add(cur.toString().trim());
    return out;
  }

  /** Column alignments for a "|---|:--:|" line, or null when it is not a separator. */
  private static int[] separator(String line) {
    if (line.indexOf('-') < 0) return null;
    List<String> parts = cells(line);
    if (parts.isEmpty() || parts.size() > MAX_TABLE_COLUMNS) return null;
    int[] a = new int[parts.size()];
    for (int k = 0; k < a.length; k++) {
      String p = parts.get(k);
      if (!p.matches(":?-{3,}:?")) return null;
      boolean l = p.startsWith(":"), r = p.endsWith(":");
      a[k] = l && r ? CENTER : r ? RIGHT : LEFT;
    }
    return a;
  }

  private static int table(String[] lines, int i, List<String> head, int[] align, List<Block> out) {
    List<List<List<Span>>> rows = new ArrayList<>();
    rows.add(row(head, align.length));
    int k = i + 2, more = 0;
    while (k < lines.length && !lines[k].trim().isEmpty() && lines[k].indexOf('|') >= 0 && fenceOf(lines[k]) == null) {
      if (rows.size() <= MAX_TABLE_ROWS) rows.add(row(cells(lines[k]), align.length));
      else more++;
      k++;
    }
    out.add(new Block(Type.TABLE, new ArrayList<Span>(), "", "", 0, 0, false, -1, rows, align, more));
    return k;
  }

  /** A row with exactly {@code width} cells: extra cells are dropped, missing ones are empty. */
  private static List<List<Span>> row(List<String> cells, int width) {
    List<List<Span>> r = new ArrayList<>();
    for (int c = 0; c < width; c++) r.add(c < cells.size() ? inline(cells.get(c), 0) : new ArrayList<Span>());
    return r;
  }

  private static String fenceOf(String line) {
    int lead = 0;
    while (lead < line.length() && lead < 4 && line.charAt(lead) == ' ') lead++;
    if (lead > 3) return null;
    String t = line.substring(lead);
    char c = t.isEmpty() ? 0 : t.charAt(0);
    if (c != '`' && c != '~') return null;
    int n = 0;
    while (n < t.length() && t.charAt(n) == c) n++;
    if (n < 3) return null;
    if (c == '`' && t.indexOf('`', n) >= 0) return null;
    return t.substring(0, n);
  }

  private static boolean closesFence(String line, String fence) {
    String t = line.trim();
    if (t.length() < fence.length()) return false;
    char c = fence.charAt(0);
    for (int k = 0; k < t.length(); k++) if (t.charAt(k) != c) return false;
    return true;
  }

  private static int headingLevel(String line) {
    String t = line.trim();
    int n = 0;
    while (n < t.length() && t.charAt(n) == '#') n++;
    if (n == 0 || n > 6 || n >= t.length() || t.charAt(n) != ' ') return 0;
    return n;
  }

  private static final class ListItem {
    boolean numbered;
    int depth, number;
    String body;
  }

  private static ListItem listItem(String line) {
    int lead = 0;
    while (lead < line.length() && (line.charAt(lead) == ' ' || line.charAt(lead) == '\t')) lead += line.charAt(lead) == '\t' ? 2 : 1;
    String t = line.trim();
    if (t.length() < 2) return null;
    ListItem li = new ListItem();
    li.depth = Math.min(lead / 2, 4);
    char c = t.charAt(0);
    if ((c == '-' || c == '*' || c == '+') && t.charAt(1) == ' ') {
      li.body = t.substring(2).trim();
      return li;
    }
    int d = 0;
    while (d < t.length() && d < 9 && Character.isDigit(t.charAt(d))) d++;
    if (d > 0 && d + 1 < t.length() && (t.charAt(d) == '.' || t.charAt(d) == ')') && t.charAt(d + 1) == ' ') {
      li.numbered = true;
      li.number = Integer.parseInt(t.substring(0, d));
      li.body = t.substring(d + 2).trim();
      return li;
    }
    return null;
  }

  // ------------------------------------------------------------------ inline

  /** Mutable budget so a pathological block cannot make parsing quadratic. */
  private static final class Budget {
    int left = SCAN_BUDGET_PER_BLOCK;
  }

  static List<Span> inline(String s, int baseStyle) {
    List<Span> out = new ArrayList<>();
    if (s.isEmpty()) return out;
    Budget budget = new Budget();
    parseInline(s, baseStyle, 0, out, budget, true);
    if (budget.left < 0) {
      out.clear();
      out.add(new Span(s, baseStyle, null, false));
    }
    return merge(out);
  }

  private static void parseInline(String s, int style, int depth, List<Span> out, Budget budget, boolean allowLinks) {
    StringBuilder lit = new StringBuilder();
    int n = s.length();
    int i = 0;
    while (i < n) {
      if (budget.left < 0) return;
      char c = s.charAt(i);
      if (c == '\\' && i + 1 < n && isEscapable(s.charAt(i + 1)) && !(s.charAt(i + 1) == '(' && s.indexOf("\\)", i + 2) > i + 2)) {
        lit.append(s.charAt(i + 1));
        i += 2;
        continue;
      }
      if (c == '`') {
        int run = runLength(s, i, '`');
        int close = findRun(s, i + run, '`', run, budget);
        if (close >= 0) {
          emit(out, lit, style);
          String code = s.substring(i + run, close);
          if (code.length() > 1 && code.charAt(0) == ' ' && code.charAt(code.length() - 1) == ' ' && !code.trim().isEmpty()) code = code.substring(1, code.length() - 1);
          out.add(new Span(code, style | CODE, null, false));
          i = close + run;
          continue;
        }
        lit.append(s, i, i + run);
        i += run;
        continue;
      }
      if (c == '\\' && i + 1 < n && s.charAt(i + 1) == '(') {
        int close = s.indexOf("\\)", i + 2);
        if (close > i + 2 && close - i <= MAX_MATH) {
          emit(out, lit, style);
          out.add(new Span(MathText.toUnicode(s.substring(i + 2, close)), style | MATH, null, false));
          i = close + 2;
          continue;
        }
      }
      if (c == '$') {
        int close = mathClose(s, i, budget);
        if (close > 0) {
          emit(out, lit, style);
          out.add(new Span(MathText.toUnicode(s.substring(i + 1, close)), style | MATH, null, false));
          i = close + 1;
          continue;
        }
      }
      if (c == '~' && depth < MAX_DEPTH && runLength(s, i, '~') == 2 && i + 2 < n && !Character.isWhitespace(s.charAt(i + 2))) {
        int close = strikeClose(s, i + 2, budget);
        if (close >= 0) {
          emit(out, lit, style);
          parseInline(s.substring(i + 2, close), style | STRIKE, depth + 1, out, budget, allowLinks);
          i = close + 2;
          continue;
        }
      }
      if (allowLinks && c == '[') {
        int[] m = matchLink(s, i, budget);
        if (m != null) {
          String label = s.substring(i + 1, m[0]);
          String raw = s.substring(m[0] + 2, m[1]);
          String url = safeUrl(raw);
          if (url != null && !label.trim().isEmpty()) {
            emit(out, lit, style);
            List<Span> inner = new ArrayList<>();
            if (depth < MAX_DEPTH) parseInline(label, style, depth + 1, inner, budget, false);
            else inner.add(new Span(label, style, null, false));
            boolean mismatch = looksLikeDifferentUrl(label, url);
            for (Span sp : merge(inner)) out.add(new Span(sp.text, sp.style, url, mismatch));
            i = m[1] + 1;
            continue;
          }
        }
      }
      if (allowLinks && (c == 'h' || c == 'H') && (i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1)))) {
        int end = bareUrlEnd(s, i);
        if (end > i) {
          String url = safeUrl(s.substring(i, end));
          if (url != null) {
            emit(out, lit, style);
            out.add(new Span(s.substring(i, end), style, url, false));
            i = end;
            continue;
          }
        }
      }
      if ((c == '*' || c == '_') && depth < MAX_DEPTH) {
        int run = runLength(s, i, c);
        if (run <= 3 && canOpen(s, i, run, c)) {
          int close = findEmphasisClose(s, i + run, c, run, budget);
          if (close >= 0) {
            emit(out, lit, style);
            int add = run == 1 ? ITALIC : run == 2 ? BOLD : BOLD | ITALIC;
            // A longer closer run (e.g. *** closing both * and **) leaves the extra markers for the inner parse.
            int closerRun = runLength(s, close, c);
            int leftover = closerRun - run;
            parseInline(s.substring(i + run, close + leftover), style | add, depth + 1, out, budget, allowLinks);
            i = close + leftover + run;
            continue;
          }
        }
        lit.append(s, i, i + run);
        i += run;
        continue;
      }
      lit.append(c);
      i++;
    }
    emit(out, lit, style);
  }

  /**
   * Closing "$" of inline maths opened at {@code i}, or -1. Pandoc's rule keeps prices as text: the opener
   * is followed by a non-space, the closer follows a non-space and is not followed by a digit.
   */
  private static int mathClose(String s, int i, Budget budget) {
    int n = s.length();
    if (i + 1 >= n || s.charAt(i + 1) == '$' || Character.isWhitespace(s.charAt(i + 1))) return -1;
    if (i > 0 && s.charAt(i - 1) == '$') return -1;
    for (int k = i + 1; k < n && k - i <= MAX_MATH; k++) {
      budget.left--;
      if (budget.left < 0) return -1;
      char c = s.charAt(k);
      if (c == '\\') {
        k++;
        continue;
      }
      if (c == '\n' && k + 1 < n && s.charAt(k + 1) == '\n') return -1;
      if (c == '$') {
        if (Character.isWhitespace(s.charAt(k - 1))) return -1;
        if (k + 1 < n && (Character.isDigit(s.charAt(k + 1)) || s.charAt(k + 1) == '$')) return -1;
        return k;
      }
    }
    return -1;
  }

  private static int strikeClose(String s, int from, Budget budget) {
    for (int k = from; k + 1 < s.length(); k++) {
      budget.left--;
      if (budget.left < 0) return -1;
      if (s.charAt(k) == '~' && s.charAt(k + 1) == '~' && !Character.isWhitespace(s.charAt(k - 1)) && runLength(s, k, '~') == 2) return k;
    }
    return -1;
  }

  private static void emit(List<Span> out, StringBuilder lit, int style) {
    if (lit.length() == 0) return;
    out.add(new Span(lit.toString(), style, null, false));
    lit.setLength(0);
  }

  private static List<Span> merge(List<Span> in) {
    List<Span> out = new ArrayList<>();
    for (Span s : in) {
      if (s.text.isEmpty()) continue;
      if (!out.isEmpty()) {
        Span p = out.get(out.size() - 1);
        if (p.style == s.style && p.url == null && s.url == null) {
          out.set(out.size() - 1, new Span(p.text + s.text, p.style, null, false));
          continue;
        }
      }
      out.add(s);
    }
    return out;
  }

  private static boolean isEscapable(char c) {
    return "\\`*_[]()#+-.!<>~|{}$".indexOf(c) >= 0;
  }

  private static int runLength(String s, int i, char c) {
    int k = i;
    while (k < s.length() && s.charAt(k) == c) k++;
    return k - i;
  }

  /** Index of a run of exactly {@code len} copies of {@code c} at or after {@code from}, or -1. */
  private static int findRun(String s, int from, char c, int len, Budget budget) {
    int k = from;
    while (k < s.length()) {
      budget.left--;
      if (budget.left < 0) return -1;
      if (s.charAt(k) == c) {
        int r = runLength(s, k, c);
        if (r == len) return k;
        k += r;
      } else k++;
    }
    return -1;
  }

  private static boolean canOpen(String s, int i, int run, char c) {
    int after = i + run;
    if (after >= s.length() || Character.isWhitespace(s.charAt(after))) return false;
    if (c == '_' && i > 0 && Character.isLetterOrDigit(s.charAt(i - 1))) return false;
    return true;
  }

  private static int findEmphasisClose(String s, int from, char c, int len, Budget budget) {
    int k = from;
    while (k < s.length()) {
      budget.left--;
      if (budget.left < 0) return -1;
      char ch = s.charAt(k);
      if (ch == '\\') {
        k += 2;
        continue;
      }
      if (ch == '`') {
        int r = runLength(s, k, '`');
        int close = findRun(s, k + r, '`', r, budget);
        k = close >= 0 ? close + r : k + r;
        continue;
      }
      if (ch == c) {
        int r = runLength(s, k, c);
        // A closer may be the leading part of a longer run (**bold *it***).
        if (r >= len && k > from && !Character.isWhitespace(s.charAt(k - 1))) {
          if (c != '_' || k + len >= s.length() || !Character.isLetterOrDigit(s.charAt(k + len))) return k;
        }
        k += r;
        continue;
      }
      k++;
    }
    return -1;
  }

  /** For "[label](url)" starting at {@code i}: returns {indexOfClosingBracket, indexOfClosingParen} or null. */
  private static int[] matchLink(String s, int i, Budget budget) {
    int depth = 0;
    int k = i;
    int close = -1;
    while (k < s.length()) {
      budget.left--;
      if (budget.left < 0) return null;
      char c = s.charAt(k);
      if (c == '\\') {
        k += 2;
        continue;
      }
      if (c == '[') depth++;
      else if (c == ']') {
        depth--;
        if (depth == 0) {
          close = k;
          break;
        }
      }
      k++;
    }
    if (close < 0 || close + 1 >= s.length() || s.charAt(close + 1) != '(') return null;
    int p = close + 2;
    int parens = 1;
    while (p < s.length()) {
      budget.left--;
      if (budget.left < 0) return null;
      char c = s.charAt(p);
      if (c == '\n' || c == ' ') return null;
      if (c == '(') parens++;
      else if (c == ')') {
        parens--;
        if (parens == 0) return new int[] {close, p};
      }
      p++;
    }
    return null;
  }

  private static int bareUrlEnd(String s, int i) {
    String rest = s.substring(i, Math.min(s.length(), i + 8)).toLowerCase(Locale.ROOT);
    if (!rest.startsWith("http://") && !rest.startsWith("https://")) return -1;
    int k = i;
    while (k < s.length() && k - i < MAX_URL + 1) {
      char c = s.charAt(k);
      if (Character.isWhitespace(c) || c == '<' || c == '>' || c == '"' || c == '`' || c == '[' || c == ']') break;
      k++;
    }
    while (k > i && ".,;:!?'*_)".indexOf(s.charAt(k - 1)) >= 0) {
      if (s.charAt(k - 1) == ')' && balanced(s.substring(i, k))) break;
      k--;
    }
    return k;
  }

  private static boolean balanced(String t) {
    int o = 0, c = 0;
    for (int k = 0; k < t.length(); k++) {
      if (t.charAt(k) == '(') o++;
      else if (t.charAt(k) == ')') c++;
    }
    return o >= c;
  }

  // ------------------------------------------------------------------ links

  /**
   * Returns a normalised absolute http/https address, or null when it must not become a link. Rejects every other
   * scheme (javascript:, data:, file:, content:, intent:, market:, tel:, ...), relative and scheme-relative
   * addresses, embedded credentials ("https://bank.com@evil.com"), empty hosts, whitespace, control and invisible
   * or bidirectional-override characters, backslashes, and over-long addresses.
   */
  public static String safeUrl(String raw) {
    if (raw == null) return null;
    String u = raw.trim();
    if (u.isEmpty() || u.length() > MAX_URL) return null;
    for (int k = 0; k < u.length(); k++) {
      char c = u.charAt(k);
      if (c <= 0x20 || c == 0x7f || c == '\\' || c == '<' || c == '>' || c == '"' || c == '`') return null;
      if (c >= 0x80 && !Character.isLetterOrDigit(c) && "-._~".indexOf(c) < 0) {
        int t = Character.getType(c);
        if (t == Character.FORMAT || t == Character.CONTROL || t == Character.SPACE_SEPARATOR || t == Character.LINE_SEPARATOR || t == Character.PARAGRAPH_SEPARATOR || t == Character.PRIVATE_USE || t == Character.UNASSIGNED || t == Character.SURROGATE)
          return null;
      }
    }
    int colon = u.indexOf(':');
    if (colon <= 0) return null;
    String scheme = u.substring(0, colon).toLowerCase(Locale.ROOT);
    if (!scheme.equals("http") && !scheme.equals("https")) return null;
    String rest = u.substring(colon + 1);
    if (!rest.startsWith("//")) return null;
    rest = rest.substring(2);
    int end = rest.length();
    for (int k = 0; k < rest.length(); k++) {
      char c = rest.charAt(k);
      if (c == '/' || c == '?' || c == '#') {
        end = k;
        break;
      }
    }
    String authority = rest.substring(0, end);
    if (authority.isEmpty() || authority.indexOf('@') >= 0) return null;
    String host = authority;
    int portAt = authority.lastIndexOf(':');
    if (authority.startsWith("[")) {
      int rb = authority.indexOf(']');
      if (rb < 0) return null;
      host = authority.substring(0, rb + 1);
      if (rb + 1 < authority.length()) {
        if (authority.charAt(rb + 1) != ':') return null;
        if (!validPort(authority.substring(rb + 2))) return null;
      }
    } else if (portAt >= 0) {
      host = authority.substring(0, portAt);
      if (!validPort(authority.substring(portAt + 1))) return null;
    }
    if (host.isEmpty() || host.startsWith(".") || host.endsWith(".") || host.contains("..")) return null;
    return scheme + "://" + rest;
  }

  private static boolean validPort(String p) {
    if (p.isEmpty() || p.length() > 5) return false;
    for (int k = 0; k < p.length(); k++) if (!Character.isDigit(p.charAt(k))) return false;
    int v = Integer.parseInt(p);
    return v >= 1 && v <= 65535;
  }

  /** The host of an address {@link #safeUrl} accepted (lower-case, no port), or "" when there is none. */
  public static String hostOf(String url) {
    if (url == null) return "";
    int s = url.indexOf("//");
    if (s < 0) return "";
    String r = url.substring(s + 2);
    int e = r.length();
    for (int k = 0; k < r.length(); k++) {
      char c = r.charAt(k);
      if (c == '/' || c == '?' || c == '#') {
        e = k;
        break;
      }
    }
    String a = r.substring(0, e);
    if (a.startsWith("[")) {
      int rb = a.indexOf(']');
      return rb < 0 ? "" : a.substring(0, rb + 1).toLowerCase(Locale.ROOT);
    }
    int p = a.lastIndexOf(':');
    return (p >= 0 ? a.substring(0, p) : a).toLowerCase(Locale.ROOT);
  }

  /** Visible text that reads like a web address or domain but names a different host than the link target. */
  static boolean looksLikeDifferentUrl(String label, String url) {
    String l = label.trim().toLowerCase(Locale.ROOT);
    if (l.isEmpty() || l.indexOf(' ') >= 0) return false;
    String shown = null;
    if (l.startsWith("http://") || l.startsWith("https://")) shown = hostOf(l);
    else if (l.matches("(www\\.)?[a-z0-9-]+(\\.[a-z0-9-]+)+(/.*)?")) shown = hostOf("//" + l);
    if (shown == null || shown.isEmpty()) return false;
    String target = hostOf(url);
    if (shown.startsWith("www.")) shown = shown.substring(4);
    if (target.startsWith("www.")) target = target.substring(4);
    return !shown.equals(target);
  }

  private Markdown() {}
}
