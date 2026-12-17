import com.victorious.bots.*;

/** Extra folder/file-name edge cases for BotFolders: invisible and bidi characters, NFC, reserved names, bounds. */
public final class BotFoldersNamesTest {
  public static void main(String[] a) {
    String uid = "A1b2C3d4E5f6";
    // Invisible, format and bidi characters are never accepted as part of a segment.
    String[] bad = {"a\u202Eb", "a\u200Bb", "a\u2066b", "a\uFEFFb", "a\u00ADb", "a\u2028b", "a\u0085b", "a\u007Fb"};
    for (String n : bad) T.check("safeSegment rejects U+" + Integer.toHexString(n.charAt(1)), !BotFolders.safeSegment(n));
    // ...and clean() removes them, so the folder and file names built from them are always safe.
    for (String n : bad) {
      T.check("folderName safe for U+" + Integer.toHexString(n.charAt(1)), BotFolders.safeSegment(BotFolders.folderName(n, uid)));
      T.check("fileName safe for U+" + Integer.toHexString(n.charAt(1)), BotFolders.safeSegment(BotFolders.fileName(n + ".txt", "x.txt")));
    }
    // A right-to-left override cannot disguise an extension: the override is replaced, not kept.
    T.check("rtl override not kept in file name", !BotFolders.fileName("report\u202Etxt.exe", "x.txt").contains("\u202E"));
    // Reserved device names are refused with any extension and any case, but ordinary look-alikes are fine.
    for (String r : new String[] {"CON", "con.txt", "Prn.md", "AUX", "NUL.tar.gz", "COM1", "com9.log", "LPT1", "lpt9.txt"})
      T.check("reserved refused: " + r, !BotFolders.safeSegment(r));
    for (String ok : new String[] {"console", "com10", "lpt0", "auxiliary.txt", "nullable", "my con.txt"})
      T.check("look-alike accepted: " + ok, BotFolders.safeSegment(ok));
    T.eq("reserved file name falls back", "fallback.md", BotFolders.fileName("CON.txt", "fallback.md"));
    T.eq("reserved folder name falls back", "bot-a1b2c3d4", BotFolders.folderName("LPT1", uid));
    // Leading/trailing dot and space are refused as segments; clean() trims them.
    for (String n : new String[] {".a", "a.", " a", "a ", "..", "a..b"}) T.check("segment refused: [" + n + "]", !BotFolders.safeSegment(n));
    T.eq("trailing dot and space trimmed", "report", BotFolders.fileName("report. . ", "x"));
    // Bounds: exactly at and over the limit.
    T.check("segment at MAX_FILE accepted", BotFolders.safeSegment(new String(new char[BotFolders.MAX_FILE]).replace('\0', 'a')));
    T.check("segment over MAX_FILE refused", !BotFolders.safeSegment(new String(new char[BotFolders.MAX_FILE + 1]).replace('\0', 'a')));
    T.check("null and empty refused", !BotFolders.safeSegment(null) && !BotFolders.safeSegment(""));
    // Composed and decomposed forms of the same name give the same folder (NFC).
    T.eq("NFC normalised", BotFolders.folderName("Caf\u00E9", uid), BotFolders.folderName("Cafe\u0301", uid));
    // Astral characters are not split into broken surrogates by the length bound.
    String emojiLetters = new String(new char[60]).replace("\0", "\uD835\uDC00"); // MATHEMATICAL BOLD CAPITAL A (a letter)
    String f = BotFolders.folderName(emojiLetters, uid);
    T.check("no lone surrogate in folder name", f.codePointCount(0, f.length()) > 0 && !hasLoneSurrogate(f));
    T.check("astral folder name safe", BotFolders.safeSegment(f));
    T.done();
  }

  static boolean hasLoneSurrogate(String s) {
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (Character.isHighSurrogate(c)) { if (i + 1 >= s.length() || !Character.isLowSurrogate(s.charAt(i + 1))) return true; i++; }
      else if (Character.isLowSurrogate(c)) return true;
    }
    return false;
  }
}
