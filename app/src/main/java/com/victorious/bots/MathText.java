package com.victorious.bots;

import java.util.HashMap;
import java.util.Map;

/**
 * Turns the LaTeX that models write for maths into readable Unicode text ({@code \frac{a}{b}} → a⁄b,
 * {@code x^2} → x², {@code \alpha} → α). This is not a typesetter: it covers the common commands, keeps
 * anything it does not know as written, and never fails. Pure Java and bounded, so it is unit-tested and
 * cannot stall the chat screen.
 */
public final class MathText {
  public static final int MAX_INPUT = 4000;
  private static final int MAX_DEPTH = 12;
  private static final Map<String, String> SYMBOLS = new HashMap<>();
  private static final Map<String, String> BLACKBOARD = new HashMap<>();
  private static final String SUP_FROM = "0123456789+-=()niax", SUP_TO = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿⁱᵃˣ";
  private static final String SUB_FROM = "0123456789+-=()aehijklmnoprstuvx", SUB_TO = "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑₕᵢⱼₖₗₘₙₒₚᵣₛₜᵤᵥₓ";

  static {
    String[][] s = {
      {"alpha", "α"}, {"beta", "β"}, {"gamma", "γ"}, {"delta", "δ"}, {"epsilon", "ε"}, {"varepsilon", "ε"}, {"zeta", "ζ"}, {"eta", "η"},
      {"theta", "θ"}, {"vartheta", "ϑ"}, {"iota", "ι"}, {"kappa", "κ"}, {"lambda", "λ"}, {"mu", "μ"}, {"nu", "ν"}, {"xi", "ξ"},
      {"pi", "π"}, {"varpi", "ϖ"}, {"rho", "ρ"}, {"sigma", "σ"}, {"tau", "τ"}, {"upsilon", "υ"}, {"phi", "φ"}, {"varphi", "φ"},
      {"chi", "χ"}, {"psi", "ψ"}, {"omega", "ω"}, {"Gamma", "Γ"}, {"Delta", "Δ"}, {"Theta", "Θ"}, {"Lambda", "Λ"}, {"Xi", "Ξ"},
      {"Pi", "Π"}, {"Sigma", "Σ"}, {"Upsilon", "Υ"}, {"Phi", "Φ"}, {"Psi", "Ψ"}, {"Omega", "Ω"},
      {"times", "×"}, {"cdot", "·"}, {"pm", "±"}, {"mp", "∓"}, {"div", "÷"}, {"ast", "∗"}, {"star", "⋆"}, {"circ", "∘"},
      {"leq", "≤"}, {"le", "≤"}, {"geq", "≥"}, {"ge", "≥"}, {"neq", "≠"}, {"ne", "≠"}, {"approx", "≈"}, {"equiv", "≡"},
      {"sim", "∼"}, {"simeq", "≃"}, {"cong", "≅"}, {"propto", "∝"}, {"ll", "≪"}, {"gg", "≫"},
      {"infty", "∞"}, {"partial", "∂"}, {"nabla", "∇"}, {"sum", "∑"}, {"prod", "∏"}, {"int", "∫"}, {"iint", "∬"}, {"oint", "∮"},
      {"in", "∈"}, {"notin", "∉"}, {"ni", "∋"}, {"subset", "⊂"}, {"supset", "⊃"}, {"subseteq", "⊆"}, {"supseteq", "⊇"},
      {"cup", "∪"}, {"cap", "∩"}, {"setminus", "∖"}, {"emptyset", "∅"}, {"varnothing", "∅"}, {"forall", "∀"}, {"exists", "∃"},
      {"neg", "¬"}, {"lnot", "¬"}, {"land", "∧"}, {"wedge", "∧"}, {"lor", "∨"}, {"vee", "∨"}, {"oplus", "⊕"}, {"otimes", "⊗"},
      {"to", "→"}, {"rightarrow", "→"}, {"leftarrow", "←"}, {"gets", "←"}, {"leftrightarrow", "↔"}, {"Rightarrow", "⇒"},
      {"Leftarrow", "⇐"}, {"Leftrightarrow", "⇔"}, {"implies", "⇒"}, {"iff", "⇔"}, {"mapsto", "↦"}, {"uparrow", "↑"}, {"downarrow", "↓"},
      {"ldots", "…"}, {"dots", "…"}, {"cdots", "⋯"}, {"vdots", "⋮"}, {"ddots", "⋱"}, {"deg", "°"}, {"angle", "∠"}, {"perp", "⊥"},
      {"parallel", "∥"}, {"mid", "∣"}, {"langle", "⟨"}, {"rangle", "⟩"}, {"lfloor", "⌊"}, {"rfloor", "⌋"}, {"lceil", "⌈"}, {"rceil", "⌉"},
      {"hbar", "ℏ"}, {"ell", "ℓ"}, {"Re", "ℜ"}, {"Im", "ℑ"}, {"aleph", "ℵ"}, {"prime", "′"}, {"degree", "°"}, {"therefore", "∴"}, {"because", "∵"},
      {"quad", "  "}, {"qquad", "    "}, {",", " "}, {";", " "}, {":", " "}, {"!", ""}, {" ", " "},
      {"{", "{"}, {"}", "}"}, {"%", "%"}, {"$", "$"}, {"&", "&"}, {"#", "#"}, {"_", "_"}, {"|", "‖"}, {"\\", "\n"},
      {"sin", "sin"}, {"cos", "cos"}, {"tan", "tan"}, {"log", "log"}, {"ln", "ln"}, {"exp", "exp"}, {"lim", "lim"}, {"max", "max"},
      {"min", "min"}, {"det", "det"}, {"arcsin", "arcsin"}, {"arccos", "arccos"}, {"arctan", "arctan"}, {"sinh", "sinh"}, {"cosh", "cosh"},
      {"tanh", "tanh"}, {"gcd", "gcd"}, {"mod", "mod"}, {"bmod", "mod"}, {"pmod", "mod"},
      {"left", ""}, {"right", ""}, {"big", ""}, {"Big", ""}, {"bigg", ""}, {"Bigg", ""}, {"displaystyle", ""}, {"limits", ""}, {"nolimits", ""},
    };
    for (String[] p : s) SYMBOLS.put(p[0], p[1]);
    BLACKBOARD.put("R", "ℝ");
    BLACKBOARD.put("N", "ℕ");
    BLACKBOARD.put("Z", "ℤ");
    BLACKBOARD.put("Q", "ℚ");
    BLACKBOARD.put("C", "ℂ");
    BLACKBOARD.put("P", "ℙ");
  }

  /** Readable Unicode for a LaTeX math fragment; the input unchanged when it is too long. */
  public static String toUnicode(String latex) {
    if (latex == null) return "";
    if (latex.length() > MAX_INPUT) return latex;
    int[] pos = {0};
    StringBuilder out = new StringBuilder();
    convert(latex, pos, out, 0, false);
    return out.toString().replaceAll("[ \\t]{3,}", "  ").trim();
  }

  /** Converts until the end, or the closing brace when {@code inGroup}. */
  private static void convert(String s, int[] pos, StringBuilder out, int depth, boolean inGroup) {
    while (pos[0] < s.length()) {
      char c = s.charAt(pos[0]);
      if (c == '}' && inGroup) {
        pos[0]++;
        return;
      }
      if (c == '{') {
        pos[0]++;
        if (depth < MAX_DEPTH) convert(s, pos, out, depth + 1, true);
        else skipGroup(s, pos);
        continue;
      }
      if (c == '^' || c == '_') {
        pos[0]++;
        String arg = argument(s, pos, depth);
        out.append(script(arg, c == '^'));
        continue;
      }
      if (c == '\\') {
        command(s, pos, out, depth);
        continue;
      }
      if (c == '~') {
        out.append(' ');
        pos[0]++;
        continue;
      }
      out.append(c);
      pos[0]++;
    }
  }

  private static void command(String s, int[] pos, StringBuilder out, int depth) {
    int start = ++pos[0];
    if (start >= s.length()) {
      out.append('\\');
      return;
    }
    String name;
    if (Character.isLetter(s.charAt(start))) {
      int k = start;
      while (k < s.length() && Character.isLetter(s.charAt(k))) k++;
      name = s.substring(start, k);
      pos[0] = k;
    } else {
      name = String.valueOf(s.charAt(start));
      pos[0] = start + 1;
    }
    switch (name) {
      case "frac":
      case "dfrac":
      case "tfrac":
        {
          String a = argument(s, pos, depth), b = argument(s, pos, depth);
          out.append(wrap(a)).append('⁄').append(wrap(b));
          return;
        }
      case "sqrt":
        {
          String index = "";
          if (pos[0] < s.length() && s.charAt(pos[0]) == '[') {
            int end = s.indexOf(']', pos[0]);
            if (end > 0) {
              index = toUnicode(s.substring(pos[0] + 1, end));
              pos[0] = end + 1;
            }
          }
          String a = argument(s, pos, depth);
          out.append(index.isEmpty() ? "" : script(index, true)).append('√').append(a.length() <= 1 ? a : "(" + a + ")");
          return;
        }
      case "text":
      case "textrm":
      case "textbf":
      case "textit":
      case "mathrm":
      case "mathbf":
      case "mathit":
      case "mathsf":
      case "mathtt":
      case "operatorname":
      case "boldsymbol":
      case "mbox":
        out.append(argument(s, pos, depth));
        return;
      case "mathbb":
        {
          String a = argument(s, pos, depth);
          String bb = BLACKBOARD.get(a);
          out.append(bb != null ? bb : a);
          return;
        }
      case "vec":
        out.append(argument(s, pos, depth)).append('⃗');
        return;
      case "hat":
        out.append(argument(s, pos, depth)).append('̂');
        return;
      case "bar":
      case "overline":
        out.append(argument(s, pos, depth)).append('̄');
        return;
      case "dot":
        out.append(argument(s, pos, depth)).append('̇');
        return;
      case "begin":
      case "end":
        argument(s, pos, depth); // environment name: matrices and alignments are shown as their rows
        return;
      default:
        String sym = SYMBOLS.get(name);
        if (sym != null) {
          out.append(sym);
          if (Character.isLetter(name.charAt(0)) && sym.length() > 1 && pos[0] < s.length() && Character.isLetterOrDigit(s.charAt(pos[0]))) out.append(' ');
        } else out.append('\\').append(name);
    }
  }

  /** One argument: a {group}, a \command, or a single character. Returns its converted text. */
  private static String argument(String s, int[] pos, int depth) {
    while (pos[0] < s.length() && s.charAt(pos[0]) == ' ') pos[0]++;
    if (pos[0] >= s.length()) return "";
    char c = s.charAt(pos[0]);
    StringBuilder b = new StringBuilder();
    if (c == '{') {
      pos[0]++;
      if (depth < MAX_DEPTH) convert(s, pos, b, depth + 1, true);
      else skipGroup(s, pos);
      return b.toString();
    }
    if (c == '\\') {
      if (depth >= MAX_DEPTH) {
        // Chains such as \\frac\\frac\\frac… nest without braces; past the limit keep the command as written
        // instead of recursing (a 4000-character input could otherwise overflow a small thread stack).
        int k = pos[0] + 1;
        if (k < s.length() && Character.isLetter(s.charAt(k))) {
          while (k < s.length() && Character.isLetter(s.charAt(k))) k++;
        } else if (k < s.length()) k++;
        String lit = s.substring(pos[0], k);
        pos[0] = k;
        return lit;
      }
      command(s, pos, b, depth + 1);
      return b.toString();
    }
    pos[0]++;
    return String.valueOf(c);
  }

  private static void skipGroup(String s, int[] pos) {
    int open = 1;
    while (pos[0] < s.length() && open > 0) {
      char c = s.charAt(pos[0]++);
      if (c == '{') open++;
      else if (c == '}') open--;
    }
  }

  private static String wrap(String a) {
    String t = a.trim();
    return t.length() <= 1 || t.matches("[A-Za-z0-9.]+") ? t : "(" + t + ")";
  }

  /** Superscript or subscript characters when every character has one; otherwise ^(…) or _(…). */
  static String script(String a, boolean sup) {
    String from = sup ? SUP_FROM : SUB_FROM, to = sup ? SUP_TO : SUB_TO;
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < a.length(); i++) {
      int k = from.indexOf(a.charAt(i));
      if (k < 0) {
        String t = a.trim();
        return (sup ? "^" : "_") + (t.length() == 1 ? t : "(" + t + ")");
      }
      b.append(to.charAt(k));
    }
    return b.toString();
  }

  private MathText() {}
}
