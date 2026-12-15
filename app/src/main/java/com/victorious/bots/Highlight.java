package com.victorious.bots;

import java.util.*;

/**
 * Light syntax colouring for code blocks in replies: keywords, strings, comments and numbers for the
 * languages models write most. A linear scan with no regular expressions over the code, bounded in size,
 * pure Java so it is unit-tested. A block with no or an unknown language hint is left plain, because a guess
 * would colour prose. Display only: the copied code is always the original text.
 */
public final class Highlight {
  public static final int KEYWORD = 1, STRING = 2, COMMENT = 3, NUMBER = 4;
  public static final int MAX_CODE = 30_000, MAX_TOKENS = 4_000;

  /** A coloured range [start, end) of the code. */
  public static final class Token {
    public final int start, end, kind;

    Token(int start, int end, int kind) {
      this.start = start;
      this.end = end;
      this.kind = kind;
    }
  }

  private static final class Lang {
    final Set<String> keywords;
    final String line;        // line comment opener, or ""
    final boolean block;      // /* ... */
    final String quotes;      // string delimiters
    final boolean triple;     // ''' and """ strings (Python)
    final boolean ignoreCase; // SQL

    Lang(String words, String line, boolean block, String quotes, boolean triple, boolean ignoreCase) {
      keywords = new HashSet<>(Arrays.asList(words.split(" ")));
      this.line = line;
      this.block = block;
      this.quotes = quotes;
      this.triple = triple;
      this.ignoreCase = ignoreCase;
    }
  }

  private static final Map<String, Lang> LANGS = new HashMap<>();

  static {
    String common = "if else for while do switch case default break continue return true false null try catch finally throw new class interface enum import package static final public private protected void this super const let var function async await yield";
    Lang java = new Lang(common + " int long short byte char boolean float double extends implements instanceof synchronized volatile transient abstract native throws assert record sealed permits", "//", true, "\"'", false, false);
    Lang kotlin = new Lang(common + " fun val object companion data sealed when is as in out override open internal lateinit suspend inline reified typealias init constructor by Int Long String Boolean Unit Any", "//", true, "\"'", false, false);
    Lang js = new Lang(common + " export from of in typeof instanceof undefined delete void get set static extends type implements readonly declare namespace module any number string boolean never unknown keyof as", "//", true, "\"'`", false, false);
    Lang c = new Lang(common + " int long short char unsigned signed float double struct union typedef sizeof extern register volatile goto auto inline namespace using template typename virtual override nullptr constexpr include define ifndef endif bool std", "//", true, "\"'", false, false);
    Lang go = new Lang("break case chan const continue default defer else fallthrough for func go goto if import interface map package range return select struct switch type var true false nil iota int string bool error byte rune float64 int64 make len append", "//", true, "\"'`", false, false);
    Lang rust = new Lang("as async await break const continue crate dyn else enum extern false fn for if impl in let loop match mod move mut pub ref return self Self static struct super trait true type unsafe use where while i32 i64 u8 u32 u64 usize f64 bool String Vec Option Some None Ok Err Result", "//", true, "\"", false, false);
    Lang py = new Lang("and as assert async await break class continue def del elif else except False finally for from global if import in is lambda None nonlocal not or pass raise return True try while with yield self print", "#", false, "\"'", true, false);
    Lang sh = new Lang("if then else elif fi for while until do done case esac in function return local export readonly echo exit set unset source alias cd sudo", "#", false, "\"'", false, false);
    Lang sql = new Lang("select from where and or not insert into values update set delete create table index view drop alter add join left right inner outer on group by order having limit offset as distinct union all null is in like between primary key foreign references default unique begin commit rollback", "--", true, "'\"", false, true);
    Lang json = new Lang("true false null", "", false, "\"", false, false);
    Lang yaml = new Lang("true false null yes no on off", "#", false, "\"'", false, false);
    for (String k : new String[] {"java", "csharp", "cs", "dart", "scala", "swift", "php"}) LANGS.put(k, java);
    for (String k : new String[] {"kotlin", "kt", "kts", "gradle"}) LANGS.put(k, kotlin);
    for (String k : new String[] {"js", "javascript", "jsx", "ts", "typescript", "tsx", "mjs", "node"}) LANGS.put(k, js);
    for (String k : new String[] {"c", "cpp", "c++", "cc", "h", "hpp", "objc"}) LANGS.put(k, c);
    LANGS.put("go", go);
    LANGS.put("golang", go);
    LANGS.put("rust", rust);
    LANGS.put("rs", rust);
    LANGS.put("python", py);
    LANGS.put("py", py);
    for (String k : new String[] {"sh", "bash", "shell", "zsh", "console", "termux"}) LANGS.put(k, sh);
    LANGS.put("sql", sql);
    LANGS.put("sqlite", sql);
    LANGS.put("json", json);
    for (String k : new String[] {"yaml", "yml", "toml", "ini", "properties"}) LANGS.put(k, yaml);
  }

  public static boolean supports(String lang) {
    return lang != null && LANGS.containsKey(lang.trim().toLowerCase(Locale.ROOT));
  }

  /** Coloured ranges in order, not overlapping; empty for unknown languages and over-long code. */
  public static List<Token> tokens(String code, String langHint) {
    List<Token> out = new ArrayList<>();
    if (code == null || code.isEmpty() || code.length() > MAX_CODE || langHint == null) return out;
    Lang l = LANGS.get(langHint.trim().toLowerCase(Locale.ROOT));
    if (l == null) return out;
    int n = code.length(), i = 0;
    while (i < n && out.size() < MAX_TOKENS) {
      char ch = code.charAt(i);
      if (!l.line.isEmpty() && code.startsWith(l.line, i) && (l.line.charAt(0) != '#' || i == 0 || !Character.isLetterOrDigit(code.charAt(i - 1)) && code.charAt(i - 1) != '$')) {
        int e = code.indexOf('\n', i);
        e = e < 0 ? n : e;
        out.add(new Token(i, e, COMMENT));
        i = e;
        continue;
      }
      if (l.block && code.startsWith("/*", i)) {
        int e = code.indexOf("*/", i + 2);
        e = e < 0 ? n : e + 2;
        out.add(new Token(i, e, COMMENT));
        i = e;
        continue;
      }
      if (l.quotes.indexOf(ch) >= 0) {
        int e;
        if (l.triple && i + 2 < n && code.charAt(i + 1) == ch && code.charAt(i + 2) == ch) {
          int close = code.indexOf("" + ch + ch + ch, i + 3);
          e = close < 0 ? n : close + 3;
        } else e = stringEnd(code, i, ch);
        out.add(new Token(i, e, STRING));
        i = e;
        continue;
      }
      if (Character.isDigit(ch) && (i == 0 || !Character.isLetterOrDigit(code.charAt(i - 1)) && code.charAt(i - 1) != '_')) {
        int e = i + 1;
        while (e < n && (Character.isLetterOrDigit(code.charAt(e)) || code.charAt(e) == '.' || code.charAt(e) == '_')) e++;
        out.add(new Token(i, e, NUMBER));
        i = e;
        continue;
      }
      if (Character.isLetter(ch) || ch == '_') {
        int e = i + 1;
        while (e < n && (Character.isLetterOrDigit(code.charAt(e)) || code.charAt(e) == '_')) e++;
        String w = code.substring(i, e);
        if (l.keywords.contains(l.ignoreCase ? w.toLowerCase(Locale.ROOT) : w) && (i == 0 || code.charAt(i - 1) != '.')) out.add(new Token(i, e, KEYWORD));
        i = e;
        continue;
      }
      i++;
    }
    return out;
  }

  /** End of a one-line string starting at {@code i}: the closing quote, the line end, or the code end. */
  private static int stringEnd(String code, int i, char q) {
    int k = i + 1;
    while (k < code.length()) {
      char c = code.charAt(k);
      if (c == '\\') {
        k += 2;
        continue;
      }
      if (c == q) return k + 1;
      if (c == '\n' && q != '`') return k;
      k++;
    }
    return code.length();
  }

  private Highlight() {}
}
