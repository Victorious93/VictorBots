import java.nio.file.*;
import java.util.*;

/**
 * Roadmap section 4 acceptance: "the pin check failing blocks the send". Source scan: in every method that builds a
 * {@code DcaExecSender}, {@code DcaBridge.verify(} must appear before it, so a certificate mismatch throws before any
 * COMPANION_EXEC request (execute, receipt or discover) leaves the app.
 */
public final class ExecPinCheckTest {
  static List<String> violations(String file, String src) {
    List<String> v = new ArrayList<>();
    int from = 0;
    while (true) {
      int at = src.indexOf("new DcaExecSender(", from);
      if (at < 0) break;
      from = at + 1;
      int start = Math.max(src.lastIndexOf("\n  private ", at), Math.max(src.lastIndexOf("\n  public ", at), src.lastIndexOf("\n  void ", at)));
      if (start < 0) start = 0;
      if (!src.substring(start, at).contains("DcaBridge.verify(")) v.add(file + ": send at offset " + at + " has no DcaBridge.verify before it in its method");
    }
    return v;
  }

  public static void main(String[] a) throws Exception {
    int sites = 0;
    List<String> all = new ArrayList<>();
    for (String f : new String[] {"JobsScreen.java", "MoreScreens.java", "MainActivity.java"}) {
      String s = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/" + f)));
      for (int i = s.indexOf("new DcaExecSender("); i >= 0; i = s.indexOf("new DcaExecSender(", i + 1)) sites++;
      all.addAll(violations(f, s));
    }
    T.check("the scan finds the known send sites", sites >= 6);
    T.eq("every exec send is preceded by the pin check", "[]", all.toString());
    T.eq("guarded send passes", 0, violations("X", "\n  private void a() {\n DcaBridge.verify(x);\n new DcaExecSender(h);\n }").size());
    T.eq("unguarded send is reported", 1, violations("X", "\n  private void a() {\n new DcaExecSender(h);\n }").size());
    T.eq("verify in an earlier method does not count", 1, violations("X", "\n  private void a() {\n DcaBridge.verify(x);\n }\n  private void b() {\n new DcaExecSender(h);\n }").size());
    T.done();
  }
}
