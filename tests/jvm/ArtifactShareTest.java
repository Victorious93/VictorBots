import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Victorious Framework — sharing a job artifact as text.
 *
 * Guards: only real, strictly valid UTF-8 text is offered as text; images, APKs and binary never are. The one file
 * share point is {@code ArtifactFileProvider} (see {@code ArtifactFilesTest}): no other file may declare a provider,
 * attach a stream or grant URI access, and that share point stays non-exported and read-only.
 */
public final class ArtifactShareTest {
  static byte[] b(String s) { return s.getBytes(StandardCharsets.UTF_8); }

  public static void main(String[] a) throws Exception {
    // 1. Text that should be offered.
    T.eq("plain report", "hello\nworld", ArtifactShare.textOf("report", "text/plain", b("hello\nworld")));
    T.eq("markdown", "# Title\n", ArtifactShare.textOf("report", "text/markdown", b("# Title\n")));
    T.eq("json by type", "{\"a\":1}", ArtifactShare.textOf("report", "application/json", b("{\"a\":1}")));
    T.eq("vendor +json", "{}", ArtifactShare.textOf("report", "application/vnd.api+json", b("{}")));
    T.eq("xml", "<a/>", ArtifactShare.textOf("report", "application/xml", b("<a/>")));
    T.eq("a patch", "--- a\n+++ b\n", ArtifactShare.textOf("patch", "text/x-diff", b("--- a\n+++ b\n")));
    T.eq("charset parameter ignored", "ok", ArtifactShare.textOf("file", "text/plain; charset=utf-8", b("ok")));
    T.eq("unknown type but real text", "log line", ArtifactShare.textOf("file", "application/octet-stream", b("log line")));
    T.eq("no type but real text", "log line", ArtifactShare.textOf("file", null, b("log line")));
    T.eq("tabs and CRLF are text", "a\tb\r\nc", ArtifactShare.textOf("report", "text/plain", b("a\tb\r\nc")));
    T.eq("non-ASCII text", "héllo 日本 😀", ArtifactShare.textOf("report", "text/plain", b("héllo 日本 😀")));

    // 2. Content that must never be offered.
    byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0x0d};
    T.eq("a screenshot kind is never shared", null, ArtifactShare.textOf("screenshot", "text/plain", b("fake")));
    T.eq("an apk kind is never shared", null, ArtifactShare.textOf("apk", "text/plain", b("fake")));
    T.eq("png bytes", null, ArtifactShare.textOf("file", "application/octet-stream", png));
    T.eq("image type", null, ArtifactShare.textOf("file", "image/png", b("text")));
    T.eq("pdf type", null, ArtifactShare.textOf("file", "application/pdf", b("text")));
    T.eq("zip type", null, ArtifactShare.textOf("file", "application/zip", b("text")));
    T.eq("android package type", null, ArtifactShare.textOf("file", "application/vnd.android.package-archive", b("text")));
    T.check("NUL byte", ArtifactShare.textOf("report", "text/plain", new byte[] {'a', 0, 'b'}) == null);
    T.check("other control character", ArtifactShare.textOf("report", "text/plain", b("a\u0007b")) == null);
    T.check("escape character", ArtifactShare.textOf("report", "text/plain", b("\u001b[31mred")) == null);
    T.check("DEL", ArtifactShare.textOf("report", "text/plain", b("a\u007fb")) == null);
    T.check("invalid UTF-8", ArtifactShare.textOf("report", "text/plain", new byte[] {'a', (byte) 0xff, (byte) 0xfe, 'b'}) == null);
    T.check("truncated multi-byte sequence", ArtifactShare.textOf("report", "text/plain", new byte[] {'a', (byte) 0xe6, (byte) 0x97}) == null);
    T.eq("empty", null, ArtifactShare.textOf("report", "text/plain", new byte[0]));
    T.eq("null data", null, ArtifactShare.textOf("report", "text/plain", null));
    byte[] over = new byte[ArtifactShare.MAX_BYTES + 1];
    Arrays.fill(over, (byte) 'x'); // valid text, so only the size bound can refuse it
    T.eq("over the size bound", null, ArtifactShare.textOf("report", "text/plain", over));
    byte[] edge = new byte[ArtifactShare.MAX_BYTES];
    Arrays.fill(edge, (byte) 'x');
    T.check("exactly at the bound is allowed", ArtifactShare.textOf("report", "text/plain", edge) != null);
    T.eq("mime with control characters is not trusted as text/", null, ArtifactShare.textOf("file", "application/pdf\n", b("text")));

    // 3. Subject line.
    T.eq("subject names the file", "VictorBots artifact: report.md", ArtifactShare.subject("report.md"));
    T.eq("blank name", "VictorBots artifact", ArtifactShare.subject("  "));
    T.eq("null name", "VictorBots artifact", ArtifactShare.subject(null));
    T.check("control characters removed from the subject", !ArtifactShare.subject("a\nb\u0000c").matches("(?s).*\\p{Cntrl}.*"));
    T.check("subject is bounded", ArtifactShare.subject(new String(new char[500]).replace((char) 0, (char) 120)).length() <= 120);

    // 4. Source scans: the promise that VictorBots shares text only.
    Path root = Paths.get(System.getProperty("user.dir"));
    Path src = root.resolve("app/src/main/java/com/victorious/bots");
    List<Path> files = new ArrayList<>();
    try (java.util.stream.Stream<Path> s = Files.walk(src)) { s.filter(p -> p.toString().endsWith(".java")).forEach(files::add); }
    for (Path f : files) {
      String code = strip(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
      String n = f.getFileName().toString();
      boolean provider = n.equals("ArtifactFileProvider.java");
      boolean shareFile = n.equals("MainActivity.java");
      T.check(n + " extends no FileProvider", !Pattern.compile("extends\\s+(android\\.\\w+\\.)*FileProvider\\b").matcher(code).find());
      if (!provider) T.check(n + " does not extend ContentProvider", !Pattern.compile("extends\\s+(android\\.content\\.)?ContentProvider\\b").matcher(code).find());
      // EXTRA_STREAM appears once, in MainActivity.shareFile, and nowhere else.
      int streams = code.split("EXTRA_STREAM", -1).length - 1;
      T.check(n + " attaches a stream only in MainActivity.shareFile", shareFile ? streams == 1 && body(code, "void shareFile(").contains("EXTRA_STREAM") : streams == 0);
      // URI-grant flags: the folder chooser in BotFolderAccess (access granted TO VictorBots), and the one-time read grant in shareFile.
      if (shareFile) {
        String rest = code.replace(body(code, "void shareFile("), "");
        T.check(n + " grants URI access only inside shareFile", !rest.contains("FLAG_GRANT_"));
      } else if (!n.equals("BotFolderAccess.java")) T.check(n + " grants no URI permission to another app", !code.contains("FLAG_GRANT_"));
      if (!n.equals("BotFolderAccess.java")) T.check(n + " keeps no lasting access to picked files (character cards, backups, avatars)", !code.contains("takePersistableUriPermission"));
      T.check(n + " does not use FileProvider.getUriForFile", !code.contains("getUriForFile"));
    }
    String manifest = new String(Files.readAllBytes(root.resolve("app/src/main/AndroidManifest.xml")), StandardCharsets.UTF_8);
    T.eq("the manifest declares exactly one <provider>", 1, manifest.split("<provider", -1).length - 1);
    T.eq("the manifest grants URI permissions only on that provider", 1, manifest.split("grantUriPermissions", -1).length - 1);
    // Receiving a share is text-only too: the only SEND filter takes text/plain and nothing else (no multiple, no images or files).
    T.eq("exactly one SEND filter", 1, manifest.split("android.intent.action.SEND\"", -1).length - 1);
    T.check("no SEND_MULTIPLE filter", !manifest.contains("SEND_MULTIPLE"));
    java.util.regex.Matcher sendFilter = Pattern.compile("(?s)<intent-filter>(?:(?!</intent-filter>).)*android\\.intent\\.action\\.SEND\"(?:(?!</intent-filter>).)*</intent-filter>").matcher(manifest);
    T.check("the SEND filter accepts text/plain only", sendFilter.find() && sendFilter.group().contains("android:mimeType=\"text/plain\"") && sendFilter.group().split("<data ", -1).length == 2 && !sendFilter.group().contains("image/") && !sendFilter.group().contains("*/*"));

    String screen = strip(new String(Files.readAllBytes(src.resolve("JobsScreen.java")), StandardCharsets.UTF_8));
    T.check("the preview offers sharing only through ArtifactShare.textOf", screen.contains("ArtifactShare.textOf(kind, mimeFor(a), data)"));
    T.check("the share button is added only when that text exists", screen.contains("if (shareable != null) box.addView(ui.button(\"Share text…\""));
    T.check("the share button goes through MainActivity.share (the text share sheet)", screen.contains("((MainActivity) h.act()).share(ArtifactShare.subject(name), shareable)"));
    T.check("JobsScreen starts no activity itself", !screen.contains("startActivity("));

    String share = strip(new String(Files.readAllBytes(src.resolve("ArtifactShare.java")), StandardCharsets.UTF_8));
    T.check("ArtifactShare has no android, file, network or intent access",
        !share.contains("android.") && !share.contains("java.io.File") && !share.contains("java.net.") && !share.contains("Intent") && !share.contains("java.nio.file"));
    T.check("ArtifactShare decodes strictly", share.contains("CodingErrorAction.REPORT") && !share.contains("CodingErrorAction.REPLACE") && !share.contains("CodingErrorAction.IGNORE"));
    T.check("images and APKs are excluded by kind", share.contains("k.equals(\"screenshot\") || k.equals(\"apk\")"));

    // 5. The text share stays bounded (shareText cuts it) and is the only share path.
    String folder = strip(new String(Files.readAllBytes(src.resolve("BotFolderAccess.java")), StandardCharsets.UTF_8));
    T.check("shareText still cuts at MAX_SHARE_CHARS", folder.contains("t.length() > MAX_SHARE_CHARS"));
    T.check("shareText is text/plain", folder.contains("setType(\"text/plain\")"));
    int at = folder.indexOf("static Intent shareText(");
    String shareBody = at < 0 ? "" : folder.substring(at);
    T.check("shareText carries no flags and no URI", at >= 0 && !shareBody.contains("addFlags") && !shareBody.contains("setFlags") && !shareBody.contains("FLAG_") && !shareBody.contains("setData"));
    T.check("the URI-grant flags in BotFolderAccess belong to the folder chooser only",
        folder.contains("new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(RW | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)") && folder.indexOf("FLAG_GRANT_") < at);

    T.done();
  }

  /** The text of the method whose signature starts with [sig], to its closing brace, or "" when it is absent. */
  static String body(String code, String sig) {
    int at = code.indexOf(sig);
    if (at < 0) return "";
    int open = code.indexOf('{', at), depth = 0;
    for (int i = open; i >= 0 && i < code.length(); i++) {
      if (code.charAt(i) == '{') depth++;
      else if (code.charAt(i) == '}' && --depth == 0) return code.substring(at, i + 1);
    }
    return "";
  }

  /** Removes comments (and keeps string literals) so scans see only code. */
  static String strip(String s) {
    StringBuilder out = new StringBuilder();
    int i = 0, n = s.length();
    while (i < n) {
      char c = s.charAt(i);
      if (c == '"') {
        out.append(c); i++;
        while (i < n && s.charAt(i) != '"') { if (s.charAt(i) == '\\' && i + 1 < n) { out.append(s.charAt(i)); i++; } out.append(s.charAt(i)); i++; }
        if (i < n) { out.append('"'); i++; }
      } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') { while (i < n && s.charAt(i) != '\n') i++; }
      else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') { i += 2; while (i + 1 < n && !(s.charAt(i) == '*' && s.charAt(i + 1) == '/')) i++; i += 2; }
      else { out.append(c); i++; }
    }
    return out.toString();
  }
}
