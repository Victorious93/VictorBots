package com.victorious.bots;

import java.io.File;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;

/**
 * Victorious Framework — rules for sharing one job artifact as a file. Pure Java.
 *
 * <p>A shared file is a fresh copy of bytes the app already downloaded and checked, written under
 * {@code cache/artifact_share/<token>/<name>}, where the token is 128 random bits. {@link ArtifactFileProvider} serves
 * only files that {@link #resolve} accepts, read-only, and only to the app the owner picks, which gets a one-time read
 * grant for that one address. APKs are never shared. Nothing here starts anything or reads the network.
 */
public final class ArtifactFiles {
  public static final String AUTHORITY = "com.victorious.bots.artifactfiles";
  public static final String DIR = "artifact_share";
  public static final int MAX_BYTES = 25 * 1024 * 1024;
  /** Shared copies older than this are removed the next time a file is shared, and all of them at app start. */
  public static final long KEEP_MS = 60L * 60 * 1000;
  private static final SecureRandom RNG = new SecureRandom();

  private ArtifactFiles() {}

  /** True when this artifact may be shared as a file: not an APK, not empty, within the size limit. */
  public static boolean shareable(String kind, String name, byte[] data) {
    if (data == null || data.length == 0 || data.length > MAX_BYTES) return false;
    String k = kind == null ? "" : kind;
    if (k.equals("apk")) return false;
    String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
    return !n.endsWith(".apk") && !n.endsWith(".apks") && !n.endsWith(".xapk");
  }

  /** A file name safe for a path segment: letters, digits, dot, dash and underscore, 1 to 80 characters. */
  public static String safeName(String name) {
    String n = name == null ? "" : name.trim();
    int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
    if (slash >= 0) n = n.substring(slash + 1);
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n.length() && b.length() < 80; i++) {
      char c = n.charAt(i);
      b.append((c < 128 && (Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_')) ? c : '_');
    }
    String s = b.toString();
    while (s.startsWith(".")) s = s.substring(1);
    return s.isEmpty() ? "artifact" : s;
  }

  public static String newToken() {
    byte[] b = new byte[16];
    RNG.nextBytes(b);
    StringBuilder s = new StringBuilder();
    for (byte x : b) s.append(String.format(Locale.ROOT, "%02x", x));
    return s.toString();
  }

  /**
   * The one file a content address may open, or null. The address must be exactly {@code /<token>/<name>}, with a
   * 32-hex-digit token and a name that {@link #safeName} leaves unchanged, and the file must sit directly in that
   * token's folder under [root]. Anything else, including "..", extra segments or a link out of the folder, is refused.
   */
  public static File resolve(File root, List<String> segments) {
    if (root == null || segments == null || segments.size() != 2) return null;
    String token = segments.get(0), name = segments.get(1);
    if (token == null || !token.matches("[0-9a-f]{32}")) return null;
    if (name == null || name.isEmpty() || !name.equals(safeName(name))) return null;
    try {
      File dir = new File(root, token).getCanonicalFile();
      File f = new File(dir, name).getCanonicalFile();
      if (!dir.getParentFile().equals(root.getCanonicalFile())) return null;
      if (!f.getParentFile().equals(dir) || !f.isFile()) return null;
      return f;
    } catch (IOException e) {
      return null;
    }
  }

  /** The type the receiving app is told, from the file name; unknown names are sent as a generic file. */
  public static String mimeFor(String name) {
    String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
    int dot = n.lastIndexOf('.');
    String ext = dot < 0 ? "" : n.substring(dot + 1);
    switch (ext) {
      case "txt": case "log": return "text/plain";
      case "md": return "text/markdown";
      case "csv": return "text/csv";
      case "json": return "application/json";
      case "xml": return "application/xml";
      case "html": case "htm": return "text/html";
      case "png": return "image/png";
      case "jpg": case "jpeg": return "image/jpeg";
      case "webp": return "image/webp";
      case "gif": return "image/gif";
      case "pdf": return "application/pdf";
      case "zip": return "application/zip";
      case "diff": case "patch": return "text/x-diff";
      default: return "application/octet-stream";
    }
  }

  /** Deletes shared copies older than [keepMs] (all of them when [keepMs] is 0). Returns how many folders went. */
  public static int prune(File root, long now, long keepMs) {
    File[] dirs = root == null ? null : root.listFiles();
    if (dirs == null) return 0;
    int n = 0;
    for (File d : dirs) {
      if (keepMs > 0 && now - d.lastModified() < keepMs) continue;
      File[] inner = d.listFiles();
      if (inner != null) for (File f : inner) f.delete();
      if (d.delete()) n++;
    }
    return n;
  }
}
