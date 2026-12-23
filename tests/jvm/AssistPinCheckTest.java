import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Companion to {@code ExecPinCheckTest}, for the COMPANION_ASSIST path: in every method that builds a request with
 * {@code DcaBridge.request(} or {@code DcaBridge.modelsRequest(}, {@code DcaBridge.verify(} must appear earlier in the same method, so a certificate
 * mismatch throws before any text chat or model-list request is handed to another app. Source scan only.
 */
public final class AssistPinCheckTest {
  /** A member declaration at 2-space indent that opens a body (method or constructor), not a field or nested type. */
  private static final Pattern MEMBER = Pattern.compile("\\n  (?! )[^\\n;=]*\\)\\s*(throws [\\w., ]+)?\\{[ \\t]*(?=\\n)");

  /** Builders of a COMPANION_ASSIST intent: the text chat request and the model-list request. */
  private static final Pattern SEND = Pattern.compile("DcaBridge\\.(request|modelsRequest)\\(");

  static List<String> violations(String file, String src) {
    List<String> v = new ArrayList<>();
    Matcher sites = SEND.matcher(src);
    while (sites.find()) {
      int at = sites.start();
      int start = 0;
      Matcher m = MEMBER.matcher(src);
      while (m.find() && m.start() < at) start = m.start();
      if (!src.substring(start, at).contains("DcaBridge.verify("))
        v.add(file + ": request at offset " + at + " has no DcaBridge.verify before it in its method");
    }
    return v;
  }

  public static void main(String[] a) throws Exception {
    int sites = 0;
    List<String> all = new ArrayList<>();
    for (String f : new String[] {"MainActivity.java", "ConnectScreen.java", "MoreScreens.java", "JobsScreen.java", "TeamScreen.java"}) {
      Path p = Paths.get("app/src/main/java/com/victorious/bots/" + f);
      if (!Files.exists(p)) continue;
      String s = new String(Files.readAllBytes(p));
      Matcher c = SEND.matcher(s);
      while (c.find()) sites++;
      all.addAll(violations(f, s));
    }
    T.check("the scan finds the known request sites", sites == 3);
    T.eq("every assist request is preceded by the pin check", "[]", all.toString());
    T.eq("guarded request passes", 0, violations("X", "\n  private void a() {\n DcaBridge.verify(x);\n DcaBridge.request(t);\n }").size());
    T.eq("unguarded request is reported", 1, violations("X", "\n  private void a() {\n DcaBridge.request(t);\n }").size());
    T.eq("verify in an earlier method does not count", 1, violations("X", "\n  private void a() {\n DcaBridge.verify(x);\n }\n  void b() throws Exception {\n DcaBridge.request(t);\n }").size());
    T.done();
  }
}
