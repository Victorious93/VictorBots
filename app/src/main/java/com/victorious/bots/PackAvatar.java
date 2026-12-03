package com.victorious.bots;

import java.util.regex.Pattern;

/**
 * Avatar images for pack bots. Pure Java: no Android, no network. A pack avatar is a small PNG
 * (at most {@link Packs#MAX_AVATAR_BYTES} bytes and {@link Packs#MAX_AVATAR_PX} pixels each side)
 * whose SHA-256 matches the manifest. Anything else is not used: the bot keeps its symbol and the
 * owner sees a note. An avatar problem never fails a whole install.
 */
public final class PackAvatar {
  /** Where installed avatar bytes go (Android: app-private files). Implementations must not throw for good input. */
  public interface Store {
    /** Saves PNG bytes for this bot and returns the stored name for {@code bots.image}. */
    String save(long botId, byte[] png) throws Exception;

    /** Best-effort removal of a stored avatar by the name {@link #save} returned. */
    void delete(String name);
  }

  /** Reads the bot's current avatar as PNG bytes already shrunk to the pack limits, or null. */
  public interface Source {
    byte[] pngFor(String storedName) throws Exception;
  }

  private static final Pattern STORED = Pattern.compile("^avatar-[0-9]+\\.png$");

  /** True for the file names this app uses for bot avatar images; guards deletes. */
  public static boolean isStoredName(String name) {
    return name != null && STORED.matcher(name).matches();
  }

  /**
   * Why these bytes cannot be the bot's avatar, or null when they can: size, PNG signature and
   * header, pixel size, and the SHA-256 the manifest names.
   */
  public static String problem(Packs.Avatar want, byte[] body) {
    if (want == null) return "No avatar is named for this bot.";
    if (body == null || body.length == 0) return "the image file is missing";
    if (body.length > Packs.MAX_AVATAR_BYTES) return "the image is larger than 256 KB";
    Packs.Errors e = Packs.errors();
    if (Packs.pngSize(body, "The image", e) == null) return e.errors.isEmpty() ? "it is not a valid PNG" : lower(e.errors.get(0));
    if (!Packs.sha256(body).equals(want.sha256)) return "its SHA-256 does not match the pack";
    return null;
  }

  /** Same checks without a manifest digest, for images the app produces itself. */
  public static String problemRaw(byte[] body) {
    if (body == null || body.length == 0) return "the image is empty";
    if (body.length > Packs.MAX_AVATAR_BYTES) return "the image is larger than 256 KB";
    Packs.Errors e = Packs.errors();
    if (Packs.pngSize(body, "The image", e) == null) return e.errors.isEmpty() ? "it is not a valid PNG" : lower(e.errors.get(0));
    return null;
  }

  private static String lower(String s) {
    String t = s.startsWith("The image ") ? s.substring("The image ".length()) : s;
    if (t.endsWith(".")) t = t.substring(0, t.length() - 1);
    return t;
  }

  private PackAvatar() {}
}
