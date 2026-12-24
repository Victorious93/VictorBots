import com.victorious.bots.*;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

public final class ActionGateTest {
  static long now = 1_000_000L;

  static final class Rec implements ActionGate.Sender {
    final List<String> sent = new ArrayList<>();
    boolean fail;
    public void deliver(String json) throws Exception {
      if (fail) throw new IllegalStateException("not installed");
      sent.add(json);
    }
  }

  /** The structural rules. Returns one message per violation across the given sources (file name -> text). */
  static List<String> violations(Map<String, String> src) {
    List<String> v = new ArrayList<>();
    for (Map.Entry<String, String> e : src.entrySet()) {
      String n = e.getKey(), s = e.getValue();
      boolean codec = n.equals("DcaExecCodec.java"), gate = n.equals("ActionGate.java"), sender = n.equals("DcaExecSender.java");
      if (s.contains("ai.droidcommand.action.COMPANION_EXEC") && !codec) v.add("exec action string in " + n);
      if (s.contains("DcaExecCodec.ACTION") && !sender) v.add("exec action used outside the sender in " + n);
      for (String call : new String[] {"DcaExecCodec.execute(", "DcaExecCodec.receipt(", "DcaExecCodec.discover("})
        if (s.contains(call) && !gate) v.add("exec request built outside ActionGate in " + n + " (" + call + ")");
      if (s.contains(".deliver(") && !gate) v.add("exec sender called outside ActionGate in " + n);
      if (s.contains("ActionGate.Sender") && !gate && !sender) v.add("exec sender implemented outside DcaExecSender in " + n);
      for (String bad : new String[] {"Shizuku", "rikka", "\"su\"", "su -c", "/system/xbin/su", "Runtime.getRuntime().exec", "new ProcessBuilder"})
        if (s.contains(bad) && !n.equals("ActionGate.java") && !n.equals("Policy.java") && !n.equals("Tiers.java") && !n.equals("MoreScreens.java")) v.add("privileged-execution code (" + bad + ") in " + n);
    }
    return v;
  }

  static Map<String, String> load() throws Exception {
    Map<String, String> m = new TreeMap<>();
    for (Path f : (Iterable<Path>) Files.walk(Paths.get("app/src/main/java"))::iterator)
      if (f.toString().endsWith(".java")) m.put(f.getFileName().toString(), new String(Files.readAllBytes(f)));
    return m;
  }

  public static void main(String[] a) throws Exception {
    Fakes.MemKV kv = new Fakes.MemKV();
    AuditLog audit = new AuditLog(kv, () -> now);
    ActionGate gate = new ActionGate(kv, audit, () -> now);
    Rec rec = new Rec();
    JSONObject noArgs = new JSONObject();

    // 1. Nothing reported: tiers are unavailable, and nothing privileged is ever sent.
    Tiers.Report none = Tiers.load(kv);
    T.eq("non-root is available", Tiers.Status.AVAILABLE, none.of(Policy.Tier.NON_ROOT, now));
    T.eq("shizuku unavailable when nothing is reported", Tiers.Status.UNAVAILABLE, none.of(Policy.Tier.SHIZUKU, now));
    T.eq("root unavailable when nothing is reported", Tiers.Status.UNAVAILABLE, none.of(Policy.Tier.ROOT, now));
    T.eq("optional tier switches default to off", false, Policy.tierSwitchOn(kv, Policy.Tier.SHIZUKU) || Policy.tierSwitchOn(kv, Policy.Tier.ROOT));
    T.eq("non-root switch is always on", true, Policy.tierSwitchOn(kv, Policy.Tier.NON_ROOT));
    ActionGate.Result r = gate.execute(rec, "req-0001-abcd", "shizuku.package.grant", noArgs, "x");
    T.eq("privileged action refused with switches off", ActionGate.Verdict.REFUSED, r.verdict);
    T.eq("  needs the shizuku tier", Policy.Tier.SHIZUKU, r.tier);
    T.eq("  nothing sent", 0, rec.sent.size());
    T.eq("root action refused too", ActionGate.Verdict.REFUSED, gate.execute(rec, "req-0002-abcd", "root.file.read", noArgs, "x").verdict);
    T.eq("read-only shizuku diagnostic refused with the switch off", ActionGate.Verdict.REFUSED, gate.execute(rec, "req-0002-state", "shizuku.device.state", noArgs, "x").verdict);
    T.eq("apk install refused with the switch off", ActionGate.Verdict.REFUSED, gate.execute(rec, "req-0002-apk", "shizuku.apk.install", new JSONObject().put("package", "com.example.app").put("sha256", "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"), "x").verdict);
    T.eq("unknown capability is not sent", ActionGate.Verdict.REFUSED, gate.execute(rec, "req-0003-abcd", "something.new", noArgs, "x").verdict);
    T.eq("  still nothing sent", 0, rec.sent.size());

    // 2. Switch on but DroidCommand reports nothing: unavailable, nothing sent.
    Policy.setTierSwitch(kv, Policy.Tier.SHIZUKU, true);
    Policy.setTierSwitch(kv, Policy.Tier.ROOT, true);
    r = gate.execute(rec, "req-0004-abcd", "shizuku.package.grant", noArgs, "x");
    T.eq("switch on, nothing reported: unavailable", ActionGate.Verdict.UNAVAILABLE, r.verdict);
    T.eq("switch on, nothing reported: the read-only diagnostic is unavailable too", ActionGate.Verdict.UNAVAILABLE, gate.execute(rec, "req-0004-state", "shizuku.device.state", noArgs, "x").verdict);
    T.eq("  nothing sent", 0, rec.sent.size());

    // 3. Even a tier DroidCommand reports as available, with the switch on, never executes in this version.
    DcaExecCodec.Reply disc = DcaExecCodec.parse("{\"v\":1,\"ok\":true,\"tiers\":{\"shizuku\":\"available\",\"root\":{\"available\":true}}}");
    T.eq("discover reply carries tiers", true, disc.hasTiers);
    gate.recordDiscover(disc);
    Tiers.Report rep = Tiers.load(kv);
    T.eq("shizuku reported available", Tiers.Status.AVAILABLE, rep.of(Policy.Tier.SHIZUKU, now));
    T.eq("root reported available (object form)", Tiers.Status.AVAILABLE, rep.of(Policy.Tier.ROOT, now));
    r = gate.execute(rec, "req-0005-abcd", "shizuku.package.grant", noArgs, "x");
    T.eq("available + switch on: a changing shizuku action is still unavailable", ActionGate.Verdict.UNAVAILABLE, r.verdict);
    T.check("  the reason says it is not a read-only diagnostic", r.reason.contains("not one of them") && r.reason.contains("Nothing was sent"));
    T.eq("  nothing sent", 0, rec.sent.size());
    T.eq("available + switch on: root is still unavailable", ActionGate.Verdict.UNAVAILABLE, gate.execute(rec, "req-0005-root", "root.file.read", noArgs, "x").verdict);
    T.eq("  nothing sent for root", 0, rec.sent.size());
    // The named read-only Shizuku diagnostic is sent once, as one execute request, with no arguments.
    r = gate.execute(rec, "req-0005-state", "shizuku.device.state", noArgs, "read device state");
    T.eq("read-only shizuku diagnostic is sent when the switch is on and shizuku is available", ActionGate.Verdict.SENT, r.verdict);
    T.eq("  exactly one request", 1, rec.sent.size());
    T.check("  it is an execute for that capability", rec.sent.get(0).contains("\"task\":\"execute\"") && rec.sent.get(0).contains("shizuku.device.state"));
    T.check("  sendable privileged list holds only read-only diagnostics", ActionGate.isSendablePrivileged("shizuku.device.state") && !ActionGate.isSendablePrivileged("shizuku.package.grant") && !ActionGate.isSendablePrivileged("root.file.read"));
    boolean argsRefused = false;
    try {
      gate.execute(rec, "req-0005-args", "shizuku.device.state", new JSONObject().put("cmd", "id"), "x");
    } catch (IllegalArgumentException e) {
      argsRefused = true;
    }
    T.check("  arguments are refused before sending", argsRefused);
    T.eq("  still one request", 1, rec.sent.size());
    // The app info diagnostic takes exactly one argument, a safe package name, and is sent once.
    r = gate.execute(rec, "req-0005-pkg", "shizuku.package.info", new JSONObject().put("package", "com.example.app"), "app info");
    T.eq("app info diagnostic is sent with a package name", ActionGate.Verdict.SENT, r.verdict);
    T.eq("  now two requests", 2, rec.sent.size());
    JSONObject pkgReq = new JSONObject(rec.sent.get(1));
    T.eq("  capability", "shizuku.package.info", pkgReq.getString("capability"));
    T.eq("  only the package argument", "com.example.app", pkgReq.getJSONObject("args").getString("package"));
    T.eq("  one key", 1, pkgReq.getJSONObject("args").length());
    T.check("  app info is on the sendable list", ActionGate.isSendablePrivileged("shizuku.package.info"));
    String[][] badPkgArgs = {
        {},
        {"package", "com.example.app; id"},
        {"package", "id"},
        {"package", "../../etc"},
        {"package", "com.example.app", "cmd", "id"},
        {"pkg", "com.example.app"},
    };
    int refusedCount = 0;
    for (String[] kvs : badPkgArgs) {
      JSONObject badArgs = new JSONObject();
      for (int i = 0; i + 1 < kvs.length; i += 2) badArgs.put(kvs[i], kvs[i + 1]);
      try {
        gate.execute(rec, "req-0005-bad" + refusedCount, "shizuku.package.info", badArgs, "x");
      } catch (IllegalArgumentException e) {
        refusedCount++;
      }
    }
    T.eq("  missing, unsafe, extra or misnamed package arguments are refused", badPkgArgs.length, refusedCount);
    boolean nonString = false;
    try {
      gate.execute(rec, "req-0005-num", "shizuku.package.info", new JSONObject().put("package", 42), "x");
    } catch (IllegalArgumentException e) {
      nonString = true;
    }
    T.check("  a non-text package is refused", nonString);
    T.eq("  still two requests", 2, rec.sent.size());
    // Crash lines takes the same single package argument.
    r = gate.execute(rec, "req-0005-crash", "shizuku.crash.lines", new JSONObject().put("package", "com.example.app"), "recent crashes");
    T.eq("crash lines diagnostic is sent with a package name", ActionGate.Verdict.SENT, r.verdict);
    T.eq("  now three requests", 3, rec.sent.size());
    T.eq("  crash lines capability", "shizuku.crash.lines", new JSONObject(rec.sent.get(2)).getString("capability"));
    boolean crashNoArg = false;
    try {
      gate.execute(rec, "req-0005-crash-none", "shizuku.crash.lines", noArgs, "x");
    } catch (IllegalArgumentException e) {
      crashNoArg = true;
    }
    T.check("  crash lines without a package is refused", crashNoArg);
    boolean crashBad = false;
    try {
      gate.execute(rec, "req-0005-crash-bad", "shizuku.crash.lines", new JSONObject().put("package", "a.b; logcat"), "x");
    } catch (IllegalArgumentException e) {
      crashBad = true;
    }
    T.check("  crash lines with an unsafe package is refused", crashBad);
    T.eq("  still three requests", 3, rec.sent.size());
    // APK install takes exactly a package and a lower-case SHA-256, never a file or path.
    String apkSha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    r = gate.execute(rec, "req-0005-apk", "shizuku.apk.install", new JSONObject().put("package", "com.example.app").put("sha256", apkSha), "install");
    T.eq("apk install is sent with a package and sha256", ActionGate.Verdict.SENT, r.verdict);
    T.eq("  now four requests", 4, rec.sent.size());
    JSONObject apkReq = new JSONObject(rec.sent.get(3));
    T.eq("  apk install capability", "shizuku.apk.install", apkReq.getString("capability"));
    T.eq("  exactly two arguments", 2, apkReq.getJSONObject("args").length());
    T.eq("  the sha256 as given", apkSha, apkReq.getJSONObject("args").getString("sha256"));
    T.check("  install is a changing action, not a read-only one", ActionGate.isChangingPrivileged("shizuku.apk.install") && !ActionGate.isSendablePrivileged("shizuku.apk.install"));
    T.check("  no other changing action is sendable", !ActionGate.isChangingPrivileged("shizuku.package.grant") && !ActionGate.isChangingPrivileged("root.file.read"));
    JSONObject[] badApkArgs = {
        new JSONObject().put("package", "com.example.app"),
        new JSONObject().put("sha256", apkSha),
        new JSONObject().put("package", "com.example.app").put("sha256", apkSha.toUpperCase(Locale.ROOT)),
        new JSONObject().put("package", "com.example.app").put("sha256", apkSha.substring(1)),
        new JSONObject().put("package", "com.example.app; id").put("sha256", apkSha),
        new JSONObject().put("package", "com.example.app").put("sha256", apkSha).put("apk_path", "/sdcard/x.apk"),
        new JSONObject().put("package", "com.example.app").put("sha256", 42),
    };
    int apkRefused = 0;
    for (JSONObject bad : badApkArgs) {
      try {
        gate.execute(rec, "req-0005-apkbad" + apkRefused, "shizuku.apk.install", bad, "x");
      } catch (IllegalArgumentException e) {
        apkRefused++;
      }
    }
    T.eq("  missing, malformed, extra or path arguments are refused before sending", badApkArgs.length, apkRefused);
    T.eq("  still four requests", 4, rec.sent.size());
    // Runtime permission grant and revoke take exactly a package and a runtime permission.
    r = gate.execute(rec, "req-0005-pgrant", "shizuku.permission.grant", new JSONObject().put("package", "com.example.app").put("permission", "android.permission.CAMERA"), "grant");
    T.eq("permission grant is sent with a package and a runtime permission", ActionGate.Verdict.SENT, r.verdict);
    r = gate.execute(rec, "req-0005-prevoke", "shizuku.permission.revoke", new JSONObject().put("package", "com.example.app").put("permission", "android.permission.POST_NOTIFICATIONS"), "revoke");
    T.eq("permission revoke is sent with a package and a runtime permission", ActionGate.Verdict.SENT, r.verdict);
    T.eq("  now six requests", 6, rec.sent.size());
    JSONObject revokeReq = new JSONObject(rec.sent.get(5));
    T.eq("  revoke capability", "shizuku.permission.revoke", revokeReq.getString("capability"));
    T.eq("  exactly two arguments", 2, revokeReq.getJSONObject("args").length());
    T.check("  grant and revoke are changing actions", ActionGate.isChangingPrivileged("shizuku.permission.grant") && ActionGate.isChangingPrivileged("shizuku.permission.revoke")
        && !ActionGate.isSendablePrivileged("shizuku.permission.grant"));
    JSONObject[] badPermArgs = {
        new JSONObject().put("package", "com.example.app"),
        new JSONObject().put("permission", "android.permission.CAMERA"),
        new JSONObject().put("package", "com.example.app").put("permission", "android.permission.WRITE_SECURE_SETTINGS"),
        new JSONObject().put("package", "com.example.app").put("permission", "android.permission.READ_LOGS"),
        new JSONObject().put("package", "com.example.app").put("permission", "CAMERA"),
        new JSONObject().put("package", "com.example.app; id").put("permission", "android.permission.CAMERA"),
        new JSONObject().put("package", "com.example.app").put("permission", "android.permission.CAMERA").put("user", "10"),
        new JSONObject().put("package", "com.example.app").put("permission", 7),
    };
    int permRefused = 0;
    for (String cap : new String[] {"shizuku.permission.grant", "shizuku.permission.revoke"}) {
      for (JSONObject bad : badPermArgs) {
        try {
          gate.execute(rec, "req-0005-permbad" + permRefused, cap, bad, "x");
        } catch (IllegalArgumentException e) {
          permRefused++;
        }
      }
    }
    T.eq("  missing, development, short-name, unsafe or extra arguments are refused before sending", badPermArgs.length * 2, permRefused);
    T.eq("  still six requests", 6, rec.sent.size());
    rec.sent.clear();
    T.eq("a stale report makes the diagnostic unavailable again", ActionGate.Verdict.UNAVAILABLE,
        new ActionGate(kv, new AuditLog(kv, () -> now), () -> now + Tiers.FRESH_MS + 1).execute(rec, "req-0005-old", "shizuku.device.state", noArgs, "x").verdict);
    T.eq("  nothing sent when stale", 0, rec.sent.size());
    T.eq("a stale report becomes unknown", Tiers.Status.UNKNOWN, rep.of(Policy.Tier.SHIZUKU, now + Tiers.FRESH_MS + 1));

    // 4. A discover reply with no tiers means unavailable (every DroidCommand build today).
    gate.recordDiscover(DcaExecCodec.parse("{\"v\":1,\"ok\":true,\"capabilities\":[{\"id\":\"device.apps.list\"}]}"));
    rep = Tiers.load(kv);
    T.eq("no tier info -> shizuku unavailable", Tiers.Status.UNAVAILABLE, rep.of(Policy.Tier.SHIZUKU, now));
    T.eq("no tier info -> root unavailable", Tiers.Status.UNAVAILABLE, rep.of(Policy.Tier.ROOT, now));
    gate.recordDiscover(DcaExecCodec.parse("{\"v\":1,\"ok\":true,\"tiers\":{\"shizuku\":\"weird\"}}"));
    rep = Tiers.load(kv);
    T.eq("unrecognised value -> unknown", Tiers.Status.UNKNOWN, rep.of(Policy.Tier.SHIZUKU, now));
    T.eq("missing key inside tiers -> unknown", Tiers.Status.UNKNOWN, rep.of(Policy.Tier.ROOT, now));
    gate.recordDiscover(DcaExecCodec.parse("not json"));
    T.eq("an unusable reply keeps the previous report", Tiers.Status.UNKNOWN, Tiers.load(kv).of(Policy.Tier.SHIZUKU, now));

    // 5. Non-privileged capabilities behave as before: one request, built by the codec.
    rec.sent.clear();
    r = gate.execute(rec, "req-0006-abcd", "device.apps.list", noArgs, "list apps");
    T.eq("non-privileged capability is sent", ActionGate.Verdict.SENT, r.verdict);
    T.eq("  exactly one request", 1, rec.sent.size());
    T.eq("  same wire format as the codec", DcaExecCodec.execute("req-0006-abcd", "device.apps.list", noArgs, now, "list apps"), rec.sent.get(0));
    gate.receipt(rec, "req-0006-abcd", "device.apps.list");
    T.eq("receipt request goes through the gate", "receipt", new JSONObject(rec.sent.get(1)).getString("task"));
    gate.discover(rec, "req-0007-abcd");
    T.eq("discover request goes through the gate", "discover", new JSONObject(rec.sent.get(2)).getString("task"));
    T.throwsIae("a bad request id is rejected", () -> gate.execute(rec, "x", "device.apps.list", noArgs, ""));
    T.eq("  and sent nothing", 3, rec.sent.size());
    rec.fail = true;
    boolean threw = false;
    try { gate.execute(rec, "req-0008-abcd", "device.apps.list", noArgs, ""); } catch (IllegalStateException e) { threw = true; }
    T.eq("a failed delivery is reported to the caller", true, threw);
    T.eq("  and audited as not sent", AuditLog.SEND_FAILED, audit.list().get(0).decision);
    rec.fail = false;

    // 6. Every decision is audited; only an executed receipt is a success.
    List<AuditLog.Entry> all = audit.list();
    T.check("decisions were audited", all.size() >= 10);
    gate.recordReceipt("device.apps.list", "denied", "The owner denied this request. Nothing ran.");
    T.eq("denied receipt is not a success", false, audit.list().get(0).isSuccess());
    T.check("  and is labelled as not a success", audit.list().get(0).label().contains("not a success"));
    gate.recordReceipt("device.apps.list", "executed", "ok");
    T.eq("executed receipt is the only success", true, audit.list().get(0).isSuccess());
    gate.recordReceipt("device.apps.list", "executed-ish", "claims success");
    T.eq("an unrecognised outcome is unknown, not success", "unknown", audit.list().get(0).outcome);
    T.eq("  not a success", false, audit.list().get(0).isSuccess());
    for (AuditLog.Entry e : audit.list())
      if (!e.decision.equals(AuditLog.RECEIPT)) T.eq("a '" + e.decision + "' entry is never a success", false, e.isSuccess());

    // 7. Structural guarantee: only ActionGate reaches the COMPANION_EXEC sender.
    Map<String, String> src = load();
    T.check("sources were found", src.containsKey("ActionGate.java") && src.containsKey("DcaExecSender.java") && src.containsKey("JobsScreen.java"));
    List<String> v = violations(src);
    for (String s : v) System.out.println("  " + s);
    T.eq("only ActionGate calls the COMPANION_EXEC sender", 0, v.size());
    T.check("the real sender source still defines deliver", src.get("DcaExecSender.java").contains("void deliver("));
    // The scan itself must catch violations.
    Map<String, String> bad = new TreeMap<>(src);
    bad.put("Sneaky.java", "class Sneaky { void x(ActionGate.Sender s) throws Exception { s.deliver(DcaExecCodec.execute(\"a\",\"b\",null,1,\"\")); } }");
    T.check("scan catches a direct sender call", violations(bad).size() >= 2);
    bad = new TreeMap<>(src);
    bad.put("Sneaky.java", "class Sneaky { Object i = new android.content.Intent(DcaExecCodec.ACTION); }");
    T.check("scan catches a second intent builder", violations(bad).size() == 1);
    bad = new TreeMap<>(src);
    bad.put("Sneaky.java", "class Sneaky { String a = \"ai.droidcommand.action.COMPANION_EXEC\"; }");
    T.check("scan catches a hard-coded action string", violations(bad).size() == 1);
    bad = new TreeMap<>(src);
    bad.put("Sneaky.java", "class Sneaky { void x() throws Exception { Runtime.getRuntime().exec(\"su\"); } }");
    T.check("scan catches shell/root execution code", violations(bad).size() >= 1);
    bad = new TreeMap<>(src);
    bad.put("Sneaky.java", "import rikka.shizuku.Shizuku; class Sneaky {}");
    T.check("scan catches Shizuku API use", violations(bad).size() >= 1);

    // 8. No Shizuku or other privileged dependency in the build files.
    String gradle = new String(Files.readAllBytes(Paths.get("app/build.gradle"))).toLowerCase(Locale.ROOT);
    T.check("no Shizuku/root library in app/build.gradle", !gradle.contains("shizuku") && !gradle.contains("rikka") && !gradle.contains("libsu") && !gradle.contains("topjohnwu"));
    String mf = new String(Files.readAllBytes(Paths.get("app/src/main/AndroidManifest.xml")));
    T.check("manifest has no Shizuku provider/permission", !mf.toLowerCase(Locale.ROOT).contains("shizuku"));
    T.done();
  }
}
