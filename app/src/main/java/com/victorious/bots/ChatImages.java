package com.victorious.bots;

import java.io.IOException;
import java.util.*;
import org.json.JSONObject;

/**
 * Keeps the images you attach in a chat (already shrunk by {@link ImageShrink}) in the app's private
 * storage, so a follow-up question can still show them to the model. Pure Java; Android's storage is
 * {@link ChatImageFiles}.
 *
 * <p>Boundaries (each has a test in ChatImagesTest):
 * <ul>
 *   <li>Only images you attached yourself, only in this app's private folder, never exported or backed up.
 *   <li>A stored file is used only if its name is one this class wrote and its bytes are still an image.
 *   <li>Earlier images go to the model only on a profile with image input on, at most {@link #MAX_HISTORY_IMAGES}
 *       of the newest, and they count against the context budget like text.
 *   <li>Files whose attachment row is gone (for example a deleted chat) are removed by {@link #prune}.
 * </ul>
 */
public final class ChatImages {
  public static final int MAX_HISTORY_IMAGES = 4;

  /** The app-private folder, replaced in tests. Names are flat: no folders. */
  public interface Files {
    byte[] read(String name) throws IOException;

    void write(String name, byte[] bytes) throws IOException;

    void delete(String name);

    List<String> list();
  }

  static boolean validName(String name) {
    return name != null && name.matches("[0-9]{1,18}\\.(jpg|png|webp|gif)");
  }

  static String fileName(long attachmentId, String mime) {
    String ext = "image/png".equals(mime) ? "png" : "image/webp".equals(mime) ? "webp" : "image/gif".equals(mime) ? "gif" : "jpg";
    return attachmentId + "." + ext;
  }

  /**
   * Stores the image of one attachment row and records its file name in {@code attachments.path}.
   *
   * @return false when the data is not an image this app would send (nothing is written then)
   */
  public static synchronized boolean save(Files files, Db db, long attachmentId, String dataUri) throws IOException {
    byte[] bytes = decode(dataUri);
    if (bytes == null) return false;
    String mime = Attachments.imageType(bytes);
    String name = fileName(attachmentId, mime);
    files.write(name, bytes);
    db.update("UPDATE attachments SET path=? WHERE id=? AND kind='image'", name, attachmentId);
    return true;
  }

  /** The stored image as a data URI, or null when it is missing, renamed or no longer an image. */
  public static String dataUri(Files files, String name) {
    if (!validName(name)) return null;
    try {
      byte[] b = files.read(name);
      String mime = b == null ? "" : Attachments.imageType(b);
      if (mime.isEmpty() || b.length > Attachments.MAX_IMAGE_BYTES) return null;
      return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(b);
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  /** Deletes stored images that no attachment row points to any more. Returns how many were deleted. */
  public static synchronized int prune(Files files, Db db) {
    Set<String> keep = new HashSet<>();
    for (JSONObject r : db.rows("SELECT path FROM attachments WHERE kind='image' AND path<>''")) keep.add(r.optString("path"));
    int n = 0;
    for (String f : files.list())
      if (!keep.contains(f)) {
        files.delete(f);
        n++;
      }
    return n;
  }

  /** Bytes of a data URI this app produced (an image under the send limit), else null. */
  static byte[] decode(String dataUri) {
    if (dataUri == null || !dataUri.startsWith("data:image/")) return null;
    int comma = dataUri.indexOf(";base64,");
    if (comma < 0) return null;
    byte[] b;
    try {
      b = Base64.getDecoder().decode(dataUri.substring(comma + 8));
    } catch (IllegalArgumentException e) {
      return null;
    }
    if (b.length == 0 || b.length > Attachments.MAX_IMAGE_BYTES || Attachments.imageType(b).isEmpty()) return null;
    return b;
  }

  private ChatImages() {}
}
