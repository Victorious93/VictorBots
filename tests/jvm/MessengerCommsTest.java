import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Source scans for the COMPANION_COMMS transport (AGENTS.md 0.4.0: verify the pinned certificate before binding, accept a reply
 * only from droidcommand-AI's uid, no exported component or inbound service). MessengerComms uses android.* so it cannot run
 * here; these checks guard its structure. No behaviour change.
 */
public final class MessengerCommsTest {
  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  static int count(String s, String needle) {
    int n = 0;
    for (int i = s.indexOf(needle); i >= 0; i = s.indexOf(needle, i + 1)) n++;
    return n;
  }

  public static void main(String[] a) throws Exception {
    String src = code(read("app/src/main/java/com/victorious/bots/MessengerComms.java"));
    int verify = src.indexOf("DcaBridge.verify(context, pin)");
    int bind = src.indexOf("context.bindService(");
    int send = src.indexOf(".send(request)");
    T.check("verifies the pinned certificate", verify >= 0);
    T.check("exactly one bindService call", count(src, "context.bindService(") == 1);
    T.check("pin is verified before binding", verify >= 0 && bind > verify);
    T.check("binding happens before sending", bind > 0 && send > bind);
    T.check("bind intent is restricted to the verified package", src.contains("new Intent(CommsCodec.ACTION).setPackage(DcaBridge.PACKAGE)"));
    T.check("uid comes from the verified package", src.contains("getApplicationInfo(DcaBridge.PACKAGE, 0).uid"));
    T.check("reply accepted only from that uid and the result type", src.contains("m.sendingUid != dcaUid || m.what != MSG_RESULT"));
    T.check("only one reply handler, so one uid check", count(src, "handleMessage(") == 1 && count(src, "sendingUid") == 1);
    T.check("no main-thread calls", src.contains("Looper.myLooper() == Looper.getMainLooper()"));
    T.check("unbinds after any bind call", src.contains("bindCalled = true;") && src.indexOf("bindCalled = true;") < bind && src.contains("unbindService(connection)"));
    T.check("an unverifiable droidcommand-AI is NotSent", count(src, "catch (SecurityException e)") >= 1 && src.contains("could not be verified"));
    T.check("no retry loop around the hand-over", !Pattern.compile("\\b(while|for)\\s*\\([^)]*\\)\\s*\\{[^}]*\\.send\\(").matcher(src).find());
    T.check("uses no broadcast or startService path", !src.contains("sendBroadcast") && !src.contains("startService") && !src.contains("startActivity"));

    String mf = read("app/src/main/AndroidManifest.xml");
    T.check("manifest declares no COMPANION_COMMS component", !mf.contains("COMPANION_COMMS"));
    // Every exported service must be the Quick Settings tile.
    Matcher m = Pattern.compile("<service\\b[^>]*>").matcher(mf);
    boolean ok = true;
    while (m.find()) {
      String tag = m.group();
      if (tag.contains("android:exported=\"true\"") && !tag.contains("BIND_QUICK_SETTINGS_TILE")) ok = false;
    }
    T.check("the only exported service is the Quick Settings tile", ok);

    // Only the two owner-initiated screens construct the transport.
    int users = 0;
    for (Path f : (Iterable<Path>) Files.walk(Paths.get("app/src/main/java"))::iterator)
      if (f.toString().endsWith(".java") && !f.getFileName().toString().equals("MessengerComms.java"))
        users += count(code(read(f.toString())), "new MessengerComms(");
    T.eq("MessengerComms is constructed in exactly two places", 2, users);

    T.done();
  }
}
