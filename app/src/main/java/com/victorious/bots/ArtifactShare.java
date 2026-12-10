package com.victorious.bots;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Victorious Framework — when a downloaded job artifact may be offered to the standard "Share to…" sheet as TEXT.
 *
 * <p>VictorBots shares text only. It has no {@code ContentProvider} or {@code FileProvider} (the build uses the
 * platform SDK alone, and a file provider would be a new component that hands files to other apps), so a binary file
 * is never shared from here; "Save a copy…" and "Save to the bot folder" remain the ways to move one. This class
 * decides which artifacts are safe to turn into text: never an image or APK, only content that decodes as strict
 * UTF-8 with no control characters other than tab, newline and carriage return, and bounded in size.
 *
 * <p>Pure Java. It never reads a file, opens a network connection or starts anything; the caller passes bytes the app
 * already downloaded and verified against the runner's SHA-256.
 */
public final class ArtifactShare {
  /** Largest artifact considered for text sharing. The share sheet itself cuts the text at {@code BotFolderAccess.MAX_SHARE_CHARS}. */
  public static final int MAX_BYTES = 400_000;

  /** The text to share, or null when this artifact must not be shared as text. */
  public static String textOf(String kind, String mime, byte[] data) {
    if (data == null || data.length == 0 || data.length > MAX_BYTES) return null;
    String k = kind == null ? "" : kind;
    if (k.equals("screenshot") || k.equals("apk")) return null;
    if (!textual(mime)) return null;
    String s;
    try {
      s = StandardCharsets.UTF_8.newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(data)).toString();
    } catch (CharacterCodingException e) {
      return null;
    }
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '\t' || c == '\n' || c == '\r') continue;
      if (c < 0x20 || c == 0x7f) return null;
    }
    return s;
  }

  /** A type that says text, or a generic/unknown type (the bytes are then checked as above). */
  static boolean textual(String mime) {
    if (mime == null || mime.trim().isEmpty()) return true;
    String m = mime.trim().toLowerCase(java.util.Locale.ROOT);
    int semi = m.indexOf(';');
    if (semi >= 0) m = m.substring(0, semi).trim();
    if (m.equals("application/octet-stream")) return true;
    if (m.startsWith("text/")) return true;
    return m.equals("application/json") || m.equals("application/xml") || m.endsWith("+json") || m.endsWith("+xml");
  }

  /** Subject line for the share sheet: the plain file name, bounded, no control characters. */
  public static String subject(String fileName) {
    StringBuilder b = new StringBuilder();
    String n = fileName == null ? "" : fileName;
    for (int i = 0; i < n.length() && b.length() < 80; i++) {
      char c = n.charAt(i);
      b.append(Character.isISOControl(c) ? ' ' : c);
    }
    String name = b.toString().trim();
    return name.isEmpty() ? "VictorBots artifact" : "VictorBots artifact: " + name;
  }

  private ArtifactShare() {}
}
