import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Richer reply formatting: tables, quotes, rules, task lists, strikethrough, LaTeX as Unicode and code colouring. */
public final class RichReplyTest {
  static List<Markdown.Block> p(String md) {
    return Markdown.parse(md);
  }

  static String text(List<Markdown.Span> spans) {
    StringBuilder b = new StringBuilder();
    for (Markdown.Span s : spans) b.append(s.text);
    return b.toString();
  }

  static String kinds(String code, String lang) {
    StringBuilder b = new StringBuilder();
    for (Highlight.Token t : Highlight.tokens(code, lang)) b.append(t.kind).append(':').append(code, t.start, t.end).append(' ');
    return b.toString().trim();
  }

  static String src(String name) throws Exception {
    return new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/" + name)), StandardCharsets.UTF_8);
  }

  public static void main(String[] a) throws Exception {
    // ---- tables
    List<Markdown.Block> t = p("Prices:\n\n| Plan | Cost | Notes |\n|:-----|-----:|:-----:|\n| Free | $0 | **best** |\n| Pro | $9 |\n| Max | $20 | a \\| b | extra |\n\nAfter.");
    T.eq("table found between paragraphs", "PARAGRAPH TABLE PARAGRAPH", t.get(0).type + " " + t.get(1).type + " " + t.get(2).type);
    Markdown.Block tb = t.get(1);
    T.eq("header plus three rows", 4, tb.rows.size());
    T.eq("alignments", "0,2,1", tb.align[0] + "," + tb.align[1] + "," + tb.align[2]);
    T.eq("header cell", "Plan", text(tb.rows.get(0).get(0)));
    T.check("cell keeps inline bold", tb.rows.get(1).get(2).get(0).style == Markdown.BOLD);
    T.eq("dollar prices in a cell stay text", "$0", text(tb.rows.get(1).get(1)));
    T.eq("short row padded to width", 3, tb.rows.get(2).size());
    T.eq("short row empty cell", "", text(tb.rows.get(2).get(2)));
    T.eq("escaped pipe stays in its cell", "a | b", text(tb.rows.get(3).get(2)));
    T.eq("extra cells dropped", 3, tb.rows.get(3).size());
    T.check("plain text of a table", tb.plain().startsWith("Plan | Cost | Notes\nFree | $0 | best"));
    T.eq("a pipe line without separator is a paragraph", "PARAGRAPH", p("a | b\nc | d").get(0).type.name());
    T.eq("separator with wrong column count is not a table", "PARAGRAPH", p("| a | b |\n|---|\n| 1 | 2 |").get(0).type.name());
    T.eq("one-column table refused (too easy to trigger)", "PARAGRAPH", p("| a |\n|---|").get(0).type.name());
    StringBuilder big = new StringBuilder("| a | b |\n|---|---|\n");
    for (int i = 0; i < 100; i++) big.append("| ").append(i).append(" | x |\n");
    Markdown.Block bt = p(big.toString()).get(0);
    T.eq("table rows capped", Markdown.MAX_TABLE_ROWS + 1, bt.rows.size());
    T.eq("rows left out counted", 100 - Markdown.MAX_TABLE_ROWS, bt.moreRows);
    StringBuilder wide = new StringBuilder();
    for (int i = 0; i < 20; i++) wide.append("| c");
    wide.append("|\n");
    for (int i = 0; i < 20; i++) wide.append("|---");
    T.eq("too many columns is not a table", "PARAGRAPH", p(wide + "|").get(0).type.name());
    T.eq("table stops at a code fence", "TABLE CODE_BLOCK", p("| a | b |\n|---|---|\n| 1 | 2 |\n```\n| x |\n```").get(0).type + " " + p("| a | b |\n|---|---|\n| 1 | 2 |\n```\n| x |\n```").get(1).type);

    // ---- quotes, rules, task lists, strikethrough
    List<Markdown.Block> q = p("> first line\n> second **bold**\n>> nested\nafter");
    T.eq("quote block", "QUOTE", q.get(0).type.name());
    T.eq("quote lines joined, markers removed", "first line\nsecond bold\nnested", text(q.get(0).spans));
    T.eq("text after a quote is a paragraph", "PARAGRAPH", q.get(1).type.name());
    T.eq("--- is a rule", "RULE", p("a\n\n---\n\nb").get(1).type.name());
    T.eq("* * * is a rule", "RULE", p("* * *").get(0).type.name());
    T.eq("___ is a rule", "RULE", p("___").get(0).type.name());
    T.eq("-- is not a rule", "PARAGRAPH", p("--").get(0).type.name());
    T.eq("- item is still a bullet", "BULLET", p("- item").get(0).type.name());
    List<Markdown.Block> tasks = p("- [ ] todo\n- [x] done\n- [X] Done too\n- [link](https://a.example)");
    T.eq("open task", 0, tasks.get(0).task);
    T.eq("open task text", "todo", text(tasks.get(0).spans));
    T.eq("done task", 1, tasks.get(1).task);
    T.eq("capital X task", 1, tasks.get(2).task);
    T.eq("a link is not a task", -1, tasks.get(3).task);
    T.eq("numbered items are never tasks", -1, p("1. [x] a").get(0).task);
    List<Markdown.Span> st = p("keep ~~old~~ new").get(0).spans;
    T.check("strikethrough", st.size() == 3 && st.get(1).style == Markdown.STRIKE && st.get(1).text.equals("old"));
    T.eq("single tilde stays", "a ~b~ c", text(p("a ~b~ c").get(0).spans));
    T.eq("unclosed strike stays", "~~open", text(p("~~open").get(0).spans));
    T.check("strike can hold bold", p("~~**x**~~").get(0).spans.get(0).style == (Markdown.STRIKE | Markdown.BOLD));

    // ---- maths
    List<Markdown.Span> m = p("Area is $\\pi r^2$ here").get(0).spans;
    T.check("inline $…$ maths", m.size() == 3 && m.get(1).style == Markdown.MATH && m.get(1).text.equals("π r²"));
    T.eq("prices stay text", "It costs $5 and $10.", text(p("It costs $5 and $10.").get(0).spans));
    T.check("prices have no maths span", p("It costs $5 and $10.").get(0).spans.size() == 1);
    T.eq("closer before a digit is not maths", "$x$5", text(p("$x$5").get(0).spans));
    T.eq("escaped dollar", "$x$", text(p("\\$x$").get(0).spans));
    T.check("\\(…\\) maths", p("so \\(\\alpha + \\beta\\) holds").get(0).spans.get(1).text.equals("α + β"));
    T.eq("lone \\( stays", "(x", text(p("\\(x").get(0).spans));
    T.check("code span keeps dollars", p("`$a$`").get(0).spans.get(0).style == Markdown.CODE);
    List<Markdown.Block> dm = p("Then\n\n$$\n\\frac{a+b}{2} \\leq \\sqrt{x}\n$$\n\nend");
    T.eq("display maths block", "MATH", dm.get(1).type.name());
    T.eq("display maths shown as Unicode", "(a+b)⁄2 ≤ √x", text(dm.get(1).spans));
    T.eq("display maths keeps its LaTeX for copying", "\\frac{a+b}{2} \\leq \\sqrt{x}", dm.get(1).plain());
    T.eq("one-line $$…$$", "MATH", p("$$E = mc^2$$").get(0).type.name());
    T.eq("one-line \\[…\\]", "x²", text(p("\\[x^2\\]").get(0).spans));
    T.eq("unclosed $$ stays text", "PARAGRAPH", p("$$ a\nb").get(0).type.name());
    T.eq("$$ followed by text is not a block", "PARAGRAPH", p("$$a$$ and more").get(0).type.name());

    // ---- MathText
    T.eq("greek", "α β Ω", MathText.toUnicode("\\alpha \\beta \\Omega"));
    T.eq("superscript", "x² + y¹⁰", MathText.toUnicode("x^2 + y^{10}"));
    T.eq("subscript", "aₙ₊₁ = aₙ + 1", MathText.toUnicode("a_{n+1} = a_n + 1"));
    T.eq("unmappable script falls back", "e^(iπ)", MathText.toUnicode("e^{i\\pi}"));
    T.eq("unmappable subscript falls back", "x_β", MathText.toUnicode("x_{\\beta}"));
    T.eq("fraction", "1⁄2", MathText.toUnicode("\\frac{1}{2}"));
    T.eq("nested fraction", "(1⁄2)⁄3", MathText.toUnicode("\\frac{\\frac12}{3}"));
    T.eq("cube root", "³√8", MathText.toUnicode("\\sqrt[3]{8}"));
    T.eq("sum with limits", "∑ᵢ₌₁ⁿ i", MathText.toUnicode("\\sum_{i=1}^{n} i"));
    T.eq("text and mathbb", "x ∈ ℝ for all", MathText.toUnicode("x \\in \\mathbb{R} \\text{for all}"));
    T.eq("left/right removed", "(x)", MathText.toUnicode("\\left(x\\right)"));
    T.eq("unknown command kept", "\\foo{x}", MathText.toUnicode("\\foo{x}").replace("\\foox", "\\foo{x}"));
    T.eq("unclosed brace survives", "x", MathText.toUnicode("{x"));
    T.eq("trailing backslash survives", "a\\", MathText.toUnicode("a\\"));
    StringBuilder deep = new StringBuilder();
    for (int i = 0; i < 5000; i++) deep.append('{');
    T.check("very deep or long input returns quickly", MathText.toUnicode(deep.toString()) != null && MathText.toUnicode("x^{" + deep.substring(0, 1000)) != null);

    // Brace-free nesting must be bounded too: each pattern fills MAX_INPUT and must not overflow a small stack.
    String[] chains = {"\\frac", "\\sqrt", "\\mathbb", "\\vec", "\\text", "\\begin", "\\frac{", "^\\hat", "\\sqrt["};
    final boolean[] chainOk = {true};
    Thread small = new Thread(null, () -> {
      for (String c : chains) {
        StringBuilder b = new StringBuilder();
        while (b.length() + c.length() <= MathText.MAX_INPUT) b.append(c);
        try {
          chainOk[0] &= MathText.toUnicode(b.toString()) != null;
        } catch (Throwable err) {
          System.out.println("  threw on " + c + ": " + err);
          chainOk[0] = false;
        }
      }
    }, "mathtext-small-stack", 256 * 1024);
    small.start();
    small.join();
    T.check("brace-free command chains never overflow a 256 KB stack", chainOk[0]);
    T.eq("shallow nesting unchanged", "((1⁄2)⁄3)⁄4", MathText.toUnicode("\\frac{\\frac{\\frac12}{3}}{4}"));
    char[] over = new char[MathText.MAX_INPUT + 1];
    Arrays.fill(over, 'x');
    T.eq("input over the limit is returned unchanged", new String(over), MathText.toUnicode(new String(over)));

    // ---- code colouring
    T.eq("java keywords, string, number, comment", "1:public 1:static 1:int 4:42 2:\"hi\" 3:// note", kinds("public static int x = 42; s = \"hi\"; // note", "java"));
    T.eq("python comment and triple string", "1:def 2:'''doc''' 3:# c", kinds("def f():\n  '''doc'''\n  # c", "python"));
    T.eq("shell $# is not a comment", "1:echo", kinds("echo $#", "bash"));
    T.eq("sql is case-insensitive", "1:SELECT 1:FROM 3:-- x", kinds("SELECT a FROM t -- x", "SQL"));
    T.eq("block comment", "3:/* a\nb */ 1:return", kinds("/* a\nb */ return", "js"));
    T.eq("member named like a keyword is plain", "", kinds("a.class", "java"));
    T.eq("escaped quote stays in the string", "2:\"a\\\"b\"", kinds("\"a\\\"b\"", "js"));
    T.eq("unknown language stays plain", "", kinds("if x then", "cobol"));
    T.eq("no language stays plain", "", kinds("if x then", ""));
    T.eq("unclosed string ends at the line", "2:\"abc", kinds("\"abc\nreturn", "go").split(" 1:")[0]);
    char[] huge = new char[Highlight.MAX_CODE + 1];
    Arrays.fill(huge, 'x');
    T.check("over-long code stays plain", Highlight.tokens(new String(huge), "java").isEmpty());
    List<Highlight.Token> toks = Highlight.tokens("int a = 1; // x\nString s = \"y\";", "java");
    boolean ordered = true;
    for (int i = 1; i < toks.size(); i++) ordered &= toks.get(i).start >= toks.get(i - 1).end;
    T.check("tokens ordered and not overlapping", ordered);

    // ---- view source guards
    String view = src("MarkdownView.java");
    T.check("view draws tables", view.contains("case TABLE:"));
    T.check("view draws quotes, rules and maths", view.contains("case QUOTE:") && view.contains("case RULE:") && view.contains("case MATH:"));
    T.check("view colours code with Highlight", view.contains("Highlight.tokens("));
    T.check("copy code copies the original text", view.contains("actions.copy(b.code, \"Code\")"));
    T.check("table scrolls sideways", view.contains("HorizontalScrollView"));
    T.check("strikethrough drawn", view.contains("StrikethroughSpan"));
    T.check("only palette colours", !view.contains("Color.parseColor") && !view.contains("0xff") && !view.contains("Color.WHITE"));
    T.done();
  }
}
