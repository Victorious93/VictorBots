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
    T.check("card file is read in offMain, failures reported", result.contains("offMain(\"Reading the card…\", () -> readBoundedBytes(picked, CharacterCard.MAX_FILE), more::cardFile, e -> more.cardReadFailed(e.getMessage()))"));
    T.check("artifact save writes in offMain and clears the pending bytes first", result.contains("artifactToSave = null;\n          offMain(\"Saving…\""));
    T.check("no direct file read left in the result handler", !result.contains("more.importChosen(readBounded(") && !result.contains("more.cardFile(readBoundedBytes(") && !result.contains("saveAvatar(data.getData()"));
    int o = main.indexOf("private <T> void offMain(");
    String off = main.substring(o, main.indexOf("\n  }\n", o));
    T.check("offMain works in app.runAsync and answers on the UI thread", off.indexOf("app.runAsync(") < off.indexOf("work.call()") && off.indexOf("runOnUiThread(") > off.indexOf("work.call()"));
    T.check("offMain drops results after the screen closed", off.contains("if (isFinishing() || isDestroyed()) return;"));
    T.check("offMain turns out-of-memory into a plain error", off.contains("catch (OutOfMemoryError e)"));
    T.done();
  }
}
