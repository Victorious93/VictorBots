import com.victorious.bots.*;
import java.util.*;

/** Highlight edge cases beyond RichReplyTest: bounds, null input, language aliases, comment openers and triple strings. */
public final class HighlightTest {
  static String kinds(String code, String lang) {
    StringBuilder b = new StringBuilder();
    for (Highlight.Token t : Highlight.tokens(code, lang)) b.append(t.kind).append(':').append(code, t.start, t.end).append(' ');
    return b.toString().trim();
  }

  public static void main(String[] a) throws Exception {
    // ---- null and empty input never throws and stays plain
    T.check("null code", Highlight.tokens(null, "java").isEmpty());
    T.check("empty code", Highlight.tokens("", "java").isEmpty());
    T.check("null language", Highlight.tokens("if x", null).isEmpty());
    T.check("supports(null) is false", !Highlight.supports(null));
    T.check("supports is case and space tolerant", Highlight.supports("  PyThOn "));
    T.check("supports rejects an unknown name", !Highlight.supports("cobol"));
    T.check("language hint matches regardless of case", !Highlight.tokens("return 1", "JAVA").isEmpty());

    // ---- size bounds
    StringBuilder many = new StringBuilder();
    for (int i = 0; i < Highlight.MAX_CODE / 2; i++) many.append("1 ");
    String manyNums = many.substring(0, Highlight.MAX_CODE);
    T.check("fixture is within the code limit", manyNums.length() <= Highlight.MAX_CODE);
    T.eq("token count is capped", Highlight.MAX_TOKENS, Highlight.tokens(manyNums, "java").size());
    T.check("code exactly at the limit is still coloured", !Highlight.tokens(new String(new char[Highlight.MAX_CODE - 1]).replace('\0', ' ') + "1", "java").isEmpty());

    // ---- comments
    T.eq("unclosed block comment runs to the end", "3:/* never closed", kinds("/* never closed", "java"));
    T.eq("python has no block comments", "", kinds("/* x */", "py"));
    T.eq("hash comment at line start", "3:# note", kinds("# note", "sh"));
    T.eq("hash inside a word is not a comment", "", kinds("a#b", "sh"));
    T.eq("shell $# is not a comment", "1:echo", kinds("echo $#", "sh"));
    T.eq("sql line comment", "1:select 3:-- c", kinds("select -- c", "sql"));

    // ---- strings
    T.eq("python triple string spans lines", "2:\"\"\"a\nb\"\"\"", kinds("\"\"\"a\nb\"\"\"", "py"));
    T.eq("unclosed triple string runs to the end", "2:'''abc", kinds("'''abc", "python"));
    T.eq("backtick string may span lines in js", "2:`a\nb`", kinds("`a\nb`", "js"));
    T.eq("go backtick string may span lines", "2:`a\nb`", kinds("`a\nb`", "go"));
    T.eq("a trailing backslash does not run past the end", "2:\"a\\", kinds("\"a\\", "java"));

    // ---- keywords and numbers
    T.eq("sql keywords ignore case", "1:SELECT 1:From", kinds("SELECT x From", "sql"));
    T.eq("java keywords are case sensitive", "", kinds("RETURN", "java"));
    T.eq("number with a letter prefix is not a number", "", kinds("v2", "java"));
    T.eq("underscore-prefixed digits are not a number", "", kinds("_1", "java"));
    T.eq("hex-like and decimal numbers are one token", "4:0x1F 4:3.14", kinds("0x1F 3.14", "c"));

    // ---- ranges are ordered and inside the code
    String code = "fun f(): Int { // c\n  return \"s\" + 12 /* b */ }";
    boolean ok = true;
    int prev = 0;
    for (Highlight.Token t : Highlight.tokens(code, "kotlin")) {
      ok &= t.start >= prev && t.end > t.start && t.end <= code.length();
      prev = t.end;
    }
    T.check("kotlin tokens ordered, non-empty, in range", ok);

    T.done();
  }
}
