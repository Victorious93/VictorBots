import com.victorious.bots.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Victorious Framework — sharing a job artifact as a file.
 *
 * <p>Checks the pure rules in {@code ArtifactFiles} (what may be shared, safe names, which address opens which file,
 * cleanup) and source-scans the one share point: {@code ArtifactFileProvider} is not exported, read-only and serves
 * only what {@code ArtifactFiles.resolve} accepts; {@code MainActivity.shareFile} asks first and grants one-time read.
 */
public final class ArtifactFilesTest {
  static byte[] b(String s) { return s.getBytes(StandardCharsets.UTF_8); }

  public static void main(String[] a) throws Exception {
    // 1. What may be shared as a file.
    T.check("a report", ArtifactFiles.shareable("report", "report.md", b("x")));
    T.check("a screenshot", ArtifactFiles.shareable("screenshot", "shot.png", b("x")));
    T.check("an apk kind is never shared", !ArtifactFiles.shareable("apk", "app.zip", b("x")));
    T.check("an .apk name is never shared", !ArtifactFiles.shareable("file", "App.APK", b("x")));
    T.check("an .apks name is never shared", !ArtifactFiles.shareable("file", "a.apks", b("x")));
    T.check("an .xapk name is never shared", !ArtifactFiles.shareable("file", "a.xapk", b("x")));
    T.check("empty is not shared", !ArtifactFiles.shareable("file", "a.txt", new byte[0]));
    T.check("null is not shared", !ArtifactFiles.shareable("file", "a.txt", null));
    T.check("exactly at the size limit", ArtifactFiles.shareable("file", "a.bin", new byte[ArtifactFiles.MAX_BYTES]));
    T.check("over the size limit", !ArtifactFiles.shareable("file", "a.bin", new byte[ArtifactFiles.MAX_BYTES + 1]));

    // 2. Safe names.
    T.eq("plain name kept", "report.md", ArtifactFiles.safeName("report.md"));
    T.eq("path parts dropped", "passwd", ArtifactFiles.safeName("../../etc/passwd"));
    T.eq("windows path dropped", "x.txt", ArtifactFiles.safeName("C:\\temp\\x.txt"));
    T.eq("leading dots removed", "hidden", ArtifactFiles.safeName("..hidden"));
    T.eq("spaces and symbols replaced", "a_b_c.txt", ArtifactFiles.safeName("a b?c.txt"));
    T.eq("non-ASCII replaced", "_.txt", ArtifactFiles.safeName("é.txt"));
    T.eq("blank becomes artifact", "artifact", ArtifactFiles.safeName("  "));
    T.eq("null becomes artifact", "artifact", ArtifactFiles.safeName(null));
    T.eq("only dots becomes artifact", "artifact", ArtifactFiles.safeName(".."));
    T.check("bounded to 80", ArtifactFiles.safeName(new String(new char[300]).replace((char) 0, 'x')).length() == 80);

    // 3. Tokens.
    String t1 = ArtifactFiles.newToken(), t2 = ArtifactFiles.newToken();
    T.check("token is 32 hex digits", t1.matches("[0-9a-f]{32}"));
    T.check("tokens differ", !t1.equals(t2));

    // 4. Which address opens which file.
    File root = Files.createTempDirectory("vb-share").toFile();
    File dir = new File(root, t1);
    T.check("token folder made", dir.mkdirs());
    File f = new File(dir, "report.md");
    Files.write(f.toPath(), b("hi"));
    File outside = new File(root.getParentFile(), "vb-outside-" + t2 + ".txt");
    Files.write(outside.toPath(), b("secret"));
    T.eq("the shared file opens", f.getCanonicalFile(), ArtifactFiles.resolve(root, Arrays.asList(t1, "report.md")));
    T.eq("wrong token", null, ArtifactFiles.resolve(root, Arrays.asList(t2, "report.md")));
    T.eq("missing file", null, ArtifactFiles.resolve(root, Arrays.asList(t1, "other.md")));
    T.eq("short token", null, ArtifactFiles.resolve(root, Arrays.asList("abc", "report.md")));
    T.eq("upper-case token", null, ArtifactFiles.resolve(root, Arrays.asList(t1.toUpperCase(Locale.ROOT), "report.md")));
    T.eq("dot-dot name", null, ArtifactFiles.resolve(root, Arrays.asList(t1, "..")));
    T.eq("dot-dot token", null, ArtifactFiles.resolve(root, Arrays.asList("..", outside.getName())));
    T.eq("unsafe name", null, ArtifactFiles.resolve(root, Arrays.asList(t1, "a b.md")));
    T.eq("one segment", null, ArtifactFiles.resolve(root, Collections.singletonList(t1)));
    T.eq("three segments", null, ArtifactFiles.resolve(root, Arrays.asList(t1, "x", "report.md")));
    T.eq("no segments", null, ArtifactFiles.resolve(root, null));
    T.eq("no root", null, ArtifactFiles.resolve(null, Arrays.asList(t1, "report.md")));
    new File(dir, "sub").mkdirs();
    T.eq("a folder is not a file", null, ArtifactFiles.resolve(root, Arrays.asList(t1, "sub")));
    try {
      Files.createSymbolicLink(new File(dir, "link.txt").toPath(), outside.toPath());
      T.eq("a link out of the folder is refused", null, ArtifactFiles.resolve(root, Arrays.asList(t1, "link.txt")));
      String t3 = ArtifactFiles.newToken();
      Files.createSymbolicLink(new File(root, t3).toPath(), root.getParentFile().toPath());
      T.eq("a token folder that links elsewhere is refused", null, ArtifactFiles.resolve(root, Arrays.asList(t3, outside.getName())));
    } catch (UnsupportedOperationException | java.io.IOException e) {
      System.out.println("SKIP symbolic links not supported here");
    }

    // 5. Types.
    T.eq("markdown", "text/markdown", ArtifactFiles.mimeFor("a.MD"));
    T.eq("png", "image/png", ArtifactFiles.mimeFor("a.png"));
    T.eq("pdf", "application/pdf", ArtifactFiles.mimeFor("a.pdf"));
    T.eq("unknown is generic", "application/octet-stream", ArtifactFiles.mimeFor("a.weird"));
    T.eq("no extension is generic", "application/octet-stream", ArtifactFiles.mimeFor("noext"));
    T.check("an APK type is never named", !ArtifactFiles.mimeFor("a.apk").contains("android"));

    // 6. Cleanup.
    File old = new File(root, ArtifactFiles.newToken());
    T.check("old folder made", old.mkdirs());
    Files.write(new File(old, "x.txt").toPath(), b("x"));
    long now = System.currentTimeMillis();
    T.check("old folder dated", old.setLastModified(now - ArtifactFiles.KEEP_MS - 1000));
    T.eq("prune removes only the old copy", 1, ArtifactFiles.prune(root, now, ArtifactFiles.KEEP_MS));
    T.check("old copy gone", !old.exists());
    T.check("fresh copy kept", f.exists());
    T.check("prune with 0 removes everything", ArtifactFiles.prune(root, now, 0) >= 1 && !dir.exists());
    T.eq("prune of a missing folder", 0, ArtifactFiles.prune(new File(root, "nope"), now, 0));
    T.eq("prune of null", 0, ArtifactFiles.prune(null, now, 0));
    outside.delete();
    root.delete();

    // 7. Source scans of the one share point.
    Path repo = Paths.get(System.getProperty("user.dir"));
    Path src = repo.resolve("app/src/main/java/com/victorious/bots");
    String prov = ArtifactShareTest.strip(new String(Files.readAllBytes(src.resolve("ArtifactFileProvider.java")), StandardCharsets.UTF_8));
    T.check("provider opens read-only only", prov.contains("if (!\"r\".equals(mode)) throw new SecurityException") && prov.contains("ParcelFileDescriptor.MODE_READ_ONLY") && !prov.contains("MODE_READ_WRITE") && !prov.contains("MODE_WRITE"));
    T.check("provider serves only what ArtifactFiles.resolve accepts", prov.contains("ArtifactFiles.resolve(new File(getContext().getCacheDir(), ArtifactFiles.DIR), uri.getPathSegments())"));
    T.check("provider checks its authority", prov.contains("ArtifactFiles.AUTHORITY.equals(uri.getAuthority())"));
    T.eq("insert, update and delete all refuse", 3, prov.split("throw new UnsupportedOperationException", -1).length - 1);
    T.check("provider reports only name and size", prov.contains("new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}"));
    T.check("provider has no network, process or other files", !prov.contains("java.net.") && !prov.contains("Runtime") && !prov.contains("ProcessBuilder") && !prov.contains("getFilesDir") && !prov.contains("getExternal") && !prov.contains("openAssetFile") && !prov.contains("call("));

    String manifest = new String(Files.readAllBytes(repo.resolve("app/src/main/AndroidManifest.xml")), StandardCharsets.UTF_8);
    int at = manifest.indexOf("<provider");
    String p = at < 0 ? "" : manifest.substring(at, manifest.indexOf("/>", at) + 2);
    T.check("the provider is ArtifactFileProvider", p.contains("android:name=\".ArtifactFileProvider\""));
    T.check("the provider has its own authority", p.contains("android:authorities=\"" + ArtifactFiles.AUTHORITY + "\""));
    T.check("the provider is not exported", p.contains("android:exported=\"false\""));
    T.check("the provider grants per address only", p.contains("android:grantUriPermissions=\"true\"") && !manifest.contains("<grant-uri-permission") && !manifest.contains("<path-permission"));
    T.check("the provider has no meta-data or paths file", !p.contains("meta-data") && !manifest.contains("FILE_PROVIDER_PATHS"));

    String main = ArtifactShareTest.strip(new String(Files.readAllBytes(src.resolve("MainActivity.java")), StandardCharsets.UTF_8));
    String share = ArtifactShareTest.body(main, "void shareFile(");
    T.check("shareFile asks first", share.startsWith("void shareFile(String name, byte[] data) {\n    guardOutbound(\"Share this file?\""));
    T.check("shareFile grants read only", share.contains("FLAG_GRANT_READ_URI_PERMISSION") && !share.contains("FLAG_GRANT_WRITE") && !share.contains("FLAG_GRANT_PERSISTABLE") && !share.contains("FLAG_GRANT_PREFIX"));
    T.check("shareFile builds the address from a fresh token and a safe name", share.contains("ArtifactFiles.newToken()") && share.contains("ArtifactFiles.safeName(name)") && share.contains(".authority(ArtifactFiles.AUTHORITY).appendPath(token).appendPath(safe)"));
    T.check("shareFile goes through the system chooser", share.contains("startActivity(Intent.createChooser(send,"));
    T.check("shareFile clears old copies", share.contains("ArtifactFiles.prune(root, System.currentTimeMillis(), ArtifactFiles.KEEP_MS)"));
    T.check("shareFile sends no package or component", !share.contains("setPackage") && !share.contains("setComponent") && !share.contains("setClass"));

    String app = ArtifactShareTest.strip(new String(Files.readAllBytes(src.resolve("BotApp.java")), StandardCharsets.UTF_8));
    T.check("all shared copies go at app start", app.contains("ArtifactFiles.prune(new java.io.File(getCacheDir(), ArtifactFiles.DIR), System.currentTimeMillis(), 0)"));

    String jobs = ArtifactShareTest.strip(new String(Files.readAllBytes(src.resolve("JobsScreen.java")), StandardCharsets.UTF_8));
    T.check("the file button shows only for a shareable artifact", jobs.contains("if (ArtifactFiles.shareable(kind, name, data)) box.addView(ui.button(\"Share file…\", () -> ((MainActivity) h.act()).shareFile(name, data), false));"));
    T.eq("shareFile is called from one place", 1, jobs.split("shareFile\\(", -1).length - 1);

    String files = ArtifactShareTest.strip(new String(Files.readAllBytes(src.resolve("ArtifactFiles.java")), StandardCharsets.UTF_8));
    T.check("ArtifactFiles has no android, network or intent access", !files.contains("android.") && !files.contains("java.net.") && !files.contains("Intent"));

    T.done();
  }
}
