import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Victorious Framework — screen-reader labels (static source checks only; no TalkBack run).
 *
 * A button whose label is only a glyph (‹ ⋮ ⇄ 📎 🎤) is announced by its Unicode name unless it carries an
 * explicit description. These checks fail if one is added without a spoken description, or an image without one.
 */
public final class A11yTest {
  static final String SRC = "app/src/main/java/com/victorious/bots/";

  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  static boolean hasLetter(String s) {
    for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.codePointAt(i))) return true;
    return false;
  }

  public static void main(String[] a) throws Exception {
    String ui = code(read(SRC + "Ui.java"));
    int icon = ui.indexOf("public Button iconButton(");
    T.check("Ui has iconButton", icon >= 0);
    String iconBody = icon < 0 ? "" : ui.substring(icon, Math.min(ui.length(), icon + 500));
    T.check("iconButton refuses a blank description", iconBody.contains("description == null") && iconBody.contains("trim().isEmpty()") && iconBody.contains("IllegalArgumentException"));
    T.check("iconButton sets the content description", iconBody.contains("b.setContentDescription(description)"));

    Pattern plain = Pattern.compile("\\b(?:ui|this\\.ui)\\.(button|chip|neonButton|navButton)\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    Pattern iconCall = Pattern.compile("\\.iconButton\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"\\s*,\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    Pattern anyIcon = Pattern.compile("\\.iconButton\\(");
    int iconCalls = 0, plainCalls = 0, images = 0;
    for (String f : new File(SRC).list()) {
      if (!f.endsWith(".java")) continue;
      String c = code(read(SRC + f));
      Matcher m = plain.matcher(c);
      while (m.find()) {
        plainCalls++;
        String label = m.group(2);
        if (!hasLetter(label)) T.check(f + ": button \"" + label + "\" has no letters, so use ui.iconButton with a spoken description", false);
      }
      Matcher am = anyIcon.matcher(c);
      int all = 0;
      while (am.find()) all++;
      Matcher im = iconCall.matcher(c);
      int good = 0;
      while (im.find()) {
        good++;
        String glyph = im.group(1), desc = im.group(2);
        T.check(f + ": icon button " + glyph + " has a described purpose", hasLetter(desc) && desc.trim().split("\\s+").length >= 2 && !desc.equals(glyph));
      }
      if (!f.equals("Ui.java")) T.eq(f + ": every iconButton call has literal glyph and description", all, good);
      iconCalls += f.equals("Ui.java") ? 0 : good;
      int at = 0;
      while ((at = c.indexOf("new ImageView(", at)) >= 0) {
        images++;
        String after = c.substring(at, Math.min(c.length(), at + 900));
        T.check(f + ": ImageView near offset " + at + " has a content description", after.contains("setContentDescription("));
        at += 10;
      }
    }
    T.check("plain buttons were scanned", plainCalls > 50);
    T.eq("icon buttons found (back x2, provider, menu x2, attach, dictate x2, earlier and later reply)", 10, iconCalls);
    T.eq("image views found (avatar, pack avatar, artifact preview, character card image)", 4, images);

    // the guard really guards: a glyph-only plain button is detected by the same pattern
    Matcher bad = plain.matcher("head.addView(ui.button(\"⋮\", this::botMenu, false)");
    T.check("self-test: a glyph-only plain button is caught", bad.find() && !hasLetter(bad.group(2)));
    Matcher ok = plain.matcher("ui.button(\"Send  ↑\", this::send, true)");
    T.check("self-test: a labelled button passes", ok.find() && hasLetter(ok.group(2)));

    // existing labels that must stay
    String main = code(read(SRC + "MainActivity.java")), team = code(read(SRC + "TeamScreen.java"));
    T.check("chat back, provider, menu, attach and dictate buttons are described", main.contains("iconButton(\"‹\", \"Back to bots\"") && main.contains("iconButton(\"⇄\"") && main.contains("iconButton(\"⋮\"") && main.contains("iconButton(\"📎\"") && main.contains("iconButton(\"🎤\""));
    T.check("team back and menu buttons are described", team.contains("iconButton(\"‹\", \"Back to conversations\"") && team.contains("iconButton(\"⋮\", \"Team conversation menu\""));
    String widget = read("app/src/main/res/layout/widget_ask.xml");
    T.check("widget actions keep their descriptions", widget.contains("Choose which bot to ask") && widget.contains("Open a chat to ask this bot"));
    T.check("tile and widget have descriptions in strings", read("app/src/main/res/values/strings.xml").contains("tile_ask_description") && read("app/src/main/res/values/strings.xml").contains("widget_description"));
    T.done();
  }
}
