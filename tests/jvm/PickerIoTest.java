import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** Picker results (export, avatar, backup import, card, saved artifact) do their file work off the UI thread. */
public final class PickerIoTest {
  public static void main(String[] a) throws Exception {
    String main = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/MainActivity.java")), StandardCharsets.UTF_8);
    int s = main.indexOf("protected void onActivityResult(");
    String result = main.substring(s, main.indexOf("\n  }\n", s));
    T.check("export runs in offMain", result.contains("offMain(\"Exporting…\"") && result.indexOf("Backup.export(app.db)") > result.indexOf("offMain(\"Exporting…\""));
    T.check("avatar decoding runs in offMain", result.contains("offMain(\"Saving the avatar…\", () -> {\n            saveAvatar(picked, bot);"));
    T.check("backup import is read in offMain", result.contains("offMain(\"Reading the backup…\", () -> readBounded(picked, Backup.MAX_BYTES), more::importChosen"));
    T.check("card file is read in offMain, failures reported", result.contains("offMain(\"Reading the card…\", () -> CardScreen.read(readBoundedBytes(picked, CharacterCard.MAX_FILE)), more::cardFile, e -> more.cardReadFailed(e.getMessage()))"));
    T.check("artifact save writes in offMain and clears the pending bytes first", result.contains("artifactToSave = null;\n          offMain(\"Saving…\""));
    T.check("no direct file read left in the result handler", !result.contains("more.importChosen(readBounded(") && !result.contains("more.cardFile(readBoundedBytes(") && !result.contains("saveAvatar(data.getData()"));
    int o = main.indexOf("<T> void offMain(");
    String off = main.substring(o, main.indexOf("\n  }\n", o));
    T.check("offMain works in app.runAsync and answers on the UI thread", off.indexOf("app.runAsync(") < off.indexOf("work.call()") && off.indexOf("runOnUiThread(") > off.indexOf("work.call()"));
    T.check("offMain drops results after the screen closed", off.contains("if (isFinishing() || isDestroyed()) return;"));
    T.check("offMain turns out-of-memory into a plain error", off.contains("catch (OutOfMemoryError e)"));
    String card = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/CardScreen.java")), StandardCharsets.UTF_8);
    int r = card.indexOf("static Read read(byte[] bytes)");
    String readFn = card.substring(r, card.indexOf("\n  }\n", r));
    T.check("card parse and preview decode happen in CardScreen.read", readFn.contains("CharacterCard.fromFile(bytes)") && readFn.contains("preview(p)"));
    int f = card.indexOf("void onFile(Read r)");
    String onFile = card.substring(f, card.indexOf("\n  }\n", f));
    T.check("onFile only takes the read result (no parse or decode on the UI thread)", !onFile.contains("fromFile") && !onFile.contains("preview(") && !onFile.contains("Bitmap"));
    int v = card.indexOf("private void review(");
    String review = card.substring(v, card.indexOf("\n  }\n", v));
    T.check("review shows the decoded preview, never decodes", review.contains("Bitmap bmp = previewBmp;") && !review.contains("preview(png)") && !review.contains("BitmapFactory"));
    int c = card.indexOf("private void create()");
    String create = card.substring(c, card.indexOf("\n  }\n", c));
    T.check("create saves the bot and avatar in offMain", create.indexOf("m.offMain(") < create.indexOf("saveBot(") && create.indexOf("m.offMain(") < create.indexOf("saveAvatarBytes(image, id)"));
    T.check("a second tap while creating does nothing", create.contains("if (creating || draft == null) return;") && create.contains("creating = true;"));
    T.check("creating is cleared on success and on failure", create.split("creating = false;", -1).length == 3);
    T.done();
  }
}
