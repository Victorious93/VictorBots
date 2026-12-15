package com.victorious.bots;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.util.*;

/**
 * Intake rules for owner-selected files. Text/source and logs are read as UTF-8 data, images only for
 * profiles that enable them, and everything else is refused with a plain reason. File content is data:
 * it is always wrapped as untrusted when sent to a model.
 */
public final class Attachments {
  public static final int MAX_READ_BYTES = 1024 * 1024;       // never read more than this from a file
  public static final int MAX_SOURCE_CHARS = 60_000;          // source files over this are refused, not cut
  public static final int LOG_HEAD = 8_000, LOG_TAIL = 40_000; // logs are shortened visibly, keeping the end
  public static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;
  /** A photo up to this size is read whole so it can be shrunk to fit {@link #MAX_IMAGE_BYTES}. */
  public static final int MAX_SOURCE_IMAGE_BYTES = 24 * 1024 * 1024;
  /** Longest side of an image sent to a model: big enough for text in screenshots, small enough for every vision API. */
  public static final int MAX_IMAGE_EDGE = 1568;
  public static final int MAX_FILES = 5;
  /** A file longer than this is not scanned to its end; it is refused. */
  public static final int MAX_SCAN_BYTES = 32 * 1024 * 1024;
  private static final int TAIL_BYTES = 4 * LOG_TAIL; // enough for LOG_TAIL characters of any UTF-8

  public static final class Result {
    public String kind = "unsupported"; // text | image | unsupported
    public String name, mime, sha256, text = "", dataUri = "", reason = "";
    public long size;
    public boolean truncated;
    /** Shown beside the file name, for example "resized to 1568×1176, location data removed". */
    public String note = "";
  }

  /**
   * Re-encodes an image for a vision model: decoded, turned upright, scaled to {@link #MAX_IMAGE_EDGE}
   * and saved again without its metadata (camera, time and location). Android's version is ImageShrink.
   */
  public interface Shrinker {
    /** @return the new image, or null when the bytes cannot be decoded as an image */
    Shrunk shrink(byte[] image, String mime) throws IOException;
  }

  public static final class Shrunk {
    public final byte[] bytes;
    public final String mime;
    public final int width, height, fromWidth, fromHeight;

    public Shrunk(byte[] bytes, String mime, int width, int height, int fromWidth, int fromHeight) {
      this.bytes = bytes;
      this.mime = mime;
      this.width = width;
      this.height = height;
      this.fromWidth = fromWidth;
      this.fromHeight = fromHeight;
    }
  }

  /** Largest power-of-two decode step that keeps both sides at or above the target (decodes less memory). */
  public static int sampleSize(int w, int h, int maxEdge) {
    int s = 1;
    while (Math.max(w, h) / (s * 2) >= maxEdge) s *= 2;
    return s;
  }

  /** Size that fits {@code maxEdge} on the longer side, keeping the aspect ratio; unchanged when it already fits. */
  public static int[] fit(int w, int h, int maxEdge) {
    if (w <= 0 || h <= 0) return new int[] {0, 0};
    int edge = Math.max(w, h);
    if (edge <= maxEdge) return new int[] {w, h};
    double k = maxEdge / (double) edge;
    return new int[] {Math.max(1, (int) Math.round(w * k)), Math.max(1, (int) Math.round(h * k))};
  }

  private static final Set<String> LOG_EXT = new HashSet<>(Arrays.asList("log", "txt", "trace", "out", "crash"));
  private static final Set<String> TEXT_EXT = new HashSet<>(Arrays.asList("java", "kt", "kts", "xml", "gradle", "json", "md", "yml", "yaml", "toml", "properties", "sh", "py", "js", "ts", "c", "cc", "cpp", "h", "hpp", "rs", "go", "cs", "swift", "sql", "html", "css", "csv", "ini", "cfg", "conf", "diff", "patch", "pro", "txt", "log", "smali"));
  private static final Map<String, String> UNSUPPORTED = new HashMap<>();

  static {
    UNSUPPORTED.put("pdf", "PDF files need a real PDF text parser, and none is built in. Export the text or paste it.");
    UNSUPPORTED.put("docx", "Word documents are not supported yet (no document parser is built in).");
    UNSUPPORTED.put("doc", "Word documents are not supported yet.");
    UNSUPPORTED.put("xlsx", "Spreadsheets are not supported yet. Export as CSV.");
    UNSUPPORTED.put("zip", "Archives are not opened. Select the files inside.");
    UNSUPPORTED.put("apk", "APK files are not read by chat. Use a PC job to inspect one.");
    UNSUPPORTED.put("gz", "Compressed files are not opened.");
    UNSUPPORTED.put("jar", "Java archives are not opened.");
    UNSUPPORTED.put("so", "Native libraries are not readable as text.");
    UNSUPPORTED.put("dex", "DEX files are not readable as text.");
    UNSUPPORTED.put("mp4", "Video is not supported.");
    UNSUPPORTED.put("mp3", "Audio is not supported.");
  }

  static String ext(String name) {
    int i = name.lastIndexOf('.');
    return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
  }

  static String sha(byte[] b) {
    return hex(sha256().digest(b));
  }

  private static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String hex(byte[] d) {
    StringBuilder s = new StringBuilder();
    for (byte x : d) s.append(String.format(Locale.ROOT, "%02x", x));
    return s.toString();
  }

  private static String utf8(byte[] b, int from, int length) throws CharacterCodingException {
    return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b, from, length)).toString();
  }

  /** Length of {@code b} without a last character that the cut left incomplete. */
  private static int wholeCharacters(byte[] b) {
    for (int i = b.length - 1; i >= 0 && i >= b.length - 4; i--) {
      int c = b[i] & 0xff;
      if ((c & 0xc0) == 0x80) continue; // continuation byte: keep looking for the lead byte
      int need = c >= 0xf0 ? 4 : c >= 0xe0 ? 3 : c >= 0xc0 ? 2 : 1;
      return i + need > b.length ? i : b.length;
    }
    return b.length;
  }

  /** Image type from magic bytes, or "" (the declared MIME type and extension are not trusted). */
  public static String imageType(byte[] b) {
    if (b.length > 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
    if (b.length > 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff) return "image/jpeg";
    if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
    if (b.length > 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return "image/gif";
    return "";
  }

  /** Display-safe file name: no path, bounded, printable. */
  public static String cleanName(String raw) {
    String n = raw == null ? "file" : raw.replace('\\', '/');
    n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").trim();
    if (n.isEmpty()) n = "file";
    return n.length() > 100 ? n.substring(0, 100) : n;
  }

  /**
   * Reads a whole selected file and classifies it. Images are kept up to their own limit, and a log over
   * the read limit keeps its real start and end. Size and checksum are those of the whole file.
   */
  public static Result read(String rawName, InputStream in) throws IOException {
    return read(rawName, in, null);
  }

  /** As {@link #read(String, InputStream)}; images go through {@code shrinker} when one is given. */
  public static Result read(String rawName, InputStream in, Shrinker shrinker) throws IOException {
    MessageDigest digest = sha256();
    ByteArrayOutputStream head = new ByteArrayOutputStream();
    byte[] ring = new byte[TAIL_BYTES], b = new byte[8192];
    long total = 0;
    int n;
    Boolean isImage = null; // decided once, from the first 16 bytes
    while ((n = in.read(b)) != -1) {
      if (total + n > MAX_SCAN_BYTES) {
        Result r = new Result();
        r.name = cleanName(rawName);
        r.size = total + n;
        String known = UNSUPPORTED.get(ext(r.name));
        r.reason = known != null ? known : "Files over " + (MAX_SCAN_BYTES / 1048576) + " MB are not read.";
        return r;
      }
      digest.update(b, 0, n);
      if (isImage == null && shrinker != null && head.size() + n >= 16) {
        byte[] probe = Arrays.copyOf(head.toByteArray(), 16);
        System.arraycopy(b, 0, probe, head.size(), Math.min(n, 16 - head.size()));
        isImage = !imageType(probe).isEmpty();
      }
      int keep = Boolean.TRUE.equals(isImage) ? MAX_SOURCE_IMAGE_BYTES : MAX_IMAGE_BYTES;
      head.write(b, 0, Math.max(0, Math.min(n, keep - head.size())));
      for (int i = 0; i < n; i++) ring[(int) ((total + i) % ring.length)] = b[i];
      total += n;
    }
    byte[] bytes = head.toByteArray();
    int limit = imageType(bytes).isEmpty() ? MAX_READ_BYTES : shrinker != null ? MAX_SOURCE_IMAGE_BYTES : MAX_IMAGE_BYTES;
    byte[] tail = null;
    if (total > limit) {
      bytes = Arrays.copyOf(bytes, limit);
      tail = new byte[(int) Math.min(total, ring.length)];
      for (int i = 0; i < tail.length; i++) tail[i] = ring[(int) ((total - tail.length + i) % ring.length)];
    }
    return classify(rawName, bytes, total > limit, tail, total, hex(digest.digest()), shrinker);
  }

  public static Result classify(String rawName, byte[] bytes, boolean sourceWasCut) {
    return classify(rawName, bytes, sourceWasCut, null, bytes.length, sha(bytes), null);
  }

  private static Result classify(String rawName, byte[] bytes, boolean sourceWasCut, byte[] tail, long size, String sha256, Shrinker shrinker) {
    Result r = new Result();
    r.name = cleanName(rawName);
    r.size = size;
    r.sha256 = sha256;
    String ext = ext(r.name);
    String img = imageType(bytes);
    if (!img.isEmpty()) {
      r.mime = img;
      int max = shrinker != null ? MAX_SOURCE_IMAGE_BYTES : MAX_IMAGE_BYTES;
      if (sourceWasCut || bytes.length > max) { // part of an image is never sent
        r.reason = "Images over " + (max / 1048576) + " MB are not accepted.";
        return r;
      }
      if (shrinker != null) {
        Shrunk sh;
        try {
          sh = shrinker.shrink(bytes, img);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
          sh = null;
        }
        if (sh != null && sh.bytes.length > 0 && sh.bytes.length <= MAX_IMAGE_BYTES && !imageType(sh.bytes).isEmpty()) {
          bytes = sh.bytes;
          img = imageType(sh.bytes);
          r.mime = img;
          r.note = (sh.width != sh.fromWidth || sh.height != sh.fromHeight ? "resized to " + sh.width + "×" + sh.height + ", " : "") + "photo details removed";
        } else if (bytes.length > MAX_IMAGE_BYTES) {
          r.reason = "This image could not be shrunk below " + (MAX_IMAGE_BYTES / 1048576) + " MB on this phone.";
          return r;
        } else {
          r.note = "sent as picked (it could not be re-encoded here)";
        }
      }
      r.kind = "image";
      r.dataUri = "data:" + img + ";base64," + Base64.getEncoder().encodeToString(bytes);
      return r;
    }
    if (UNSUPPORTED.containsKey(ext)) {
      r.mime = "application/octet-stream";
      r.reason = UNSUPPORTED.get(ext);
      return r;
    }
    if (bytes.length > 4 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F') {
      r.reason = UNSUPPORTED.get("pdf");
      return r;
    }
    if (bytes.length > 2 && bytes[0] == 'P' && bytes[1] == 'K') {
      r.reason = "This looks like a ZIP-based file (archive, Office document or APK). It is not supported.";
      return r;
    }
    int probe = Math.min(bytes.length, 8192);
    for (int i = 0; i < probe; i++)
      if (bytes[i] == 0) {
        r.reason = "This is a binary file. Only text, source files, logs and images are supported.";
        return r;
      }
    String text, end = null;
    try {
      text = utf8(bytes, 0, sourceWasCut ? wholeCharacters(bytes) : bytes.length);
      if (tail != null) {
        int from = 0; // the tail may start inside a character
        while (from < 3 && from < tail.length && (tail[from] & 0xc0) == 0x80) from++;
        end = utf8(tail, from, tail.length - from);
      }
    } catch (CharacterCodingException e) {
      r.reason = "This file is not valid UTF-8 text.";
      return r;
    }
    r.mime = "text/plain";
    boolean log = LOG_EXT.contains(ext) && !TEXT_EXT.contains(ext) || ext.equals("log") || ext.equals("trace") || ext.equals("crash");
    if (!TEXT_EXT.contains(ext) && !ext.isEmpty() && !LOG_EXT.contains(ext)) {
      // Unknown extension but valid text: accept, it is still only data.
    }
    if (sourceWasCut) {
      r.reason = "This file is larger than the " + (MAX_READ_BYTES / 1024) + " KB read limit.";
      if (!log) return r;
    }
    if (end != null) {
      String start = text.substring(0, Math.min(LOG_HEAD, text.length()));
      end = end.substring(Math.max(0, end.length() - LOG_TAIL));
      long omitted = size - start.getBytes(StandardCharsets.UTF_8).length - end.getBytes(StandardCharsets.UTF_8).length;
      text = start + "\n…[" + omitted + " bytes omitted from the middle of this log]…\n" + end;
      r.truncated = true;
    } else if (text.length() > MAX_SOURCE_CHARS) {
      if (!log) {
        r.reason = "This file has " + text.length() + " characters; the limit for source files is " + MAX_SOURCE_CHARS + ". Select a smaller part. Nothing was cut silently.";
        return r;
      }
      text = text.substring(0, LOG_HEAD) + "\n…[" + (text.length() - LOG_HEAD - LOG_TAIL) + " characters omitted from the middle of this log]…\n" + text.substring(text.length() - LOG_TAIL);
      r.truncated = true;
    }
    r.kind = "text";
    r.text = text;
    r.reason = "";
    return r;
  }

  private Attachments() {}
}
