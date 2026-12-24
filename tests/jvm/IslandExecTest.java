import com.victorious.bots.*;
import org.json.JSONObject;

/** VictorLaunch Island app requests: off by default, argument-checked, and narrowed per bot. */
public final class IslandExecTest {
  static long now = 1_000_000L;

  static final class Rec implements ActionGate.Sender {
    final java.util.List<String> sent = new java.util.ArrayList<>();
    public void deliver(String json) {
      sent.add(json);
    }
  }

  static int refused(ActionGate gate, Rec rec, String cap, JSONObject... bad) throws Exception {
    int n = 0;
    for (JSONObject args : bad) {
      try {
        gate.execute(rec, "req-island-bad-" + n + "-" + cap.length(), cap, args, "x");
      } catch (IllegalArgumentException e) {
        n++;
      }
    }
    return n;
  }

  public static void main(String[] a) throws Exception {
    Fakes.MemKV kv = new Fakes.MemKV();
    ActionGate gate = new ActionGate(kv, new AuditLog(kv, () -> now), () -> now);
    Rec rec = new Rec();
    JSONObject freeze = new JSONObject().put("package", "com.example.chat").put("action", "freeze");

    T.eq("the three Island capabilities need the Island tier", Policy.Tier.ISLAND, ActionGate.tierFor(IslandExec.APP_SET));
    T.eq("  list too", Policy.Tier.ISLAND, ActionGate.tierFor(IslandExec.APPS_LIST));
    T.eq("the Island switch is off by default", false, Policy.tierSwitchOn(kv, Policy.Tier.ISLAND));
    ActionGate.Result r = gate.execute(rec, "req-island-0001", IslandExec.APP_SET, freeze, "x");
    T.eq("refused while the switch is off", ActionGate.Verdict.REFUSED, r.verdict);
    T.eq("  nothing sent", 0, rec.sent.size());

    gate.recordDiscover(DcaExecCodec.parse("{\"v\":1,\"ok\":true,\"capabilities\":[{\"id\":\"island.apps.list\"},{\"id\":\"island.app.set\"}]}"));
    T.eq("a discover listing Island makes the tier available", Tiers.Status.AVAILABLE, Tiers.load(kv).of(Policy.Tier.ISLAND, now));
    T.eq("  but never turns the switch on", false, Policy.tierSwitchOn(kv, Policy.Tier.ISLAND));

    Policy.setTierSwitch(kv, Policy.Tier.ISLAND, true);
    r = gate.execute(rec, "req-island-0002", IslandExec.APP_SET, freeze, "x");
    T.eq("a freeze is sent once the switch is on", ActionGate.Verdict.SENT, r.verdict);
    JSONObject sent = new JSONObject(rec.sent.get(0));
    T.eq("  as island.app.set", "island.app.set", sent.getString("capability"));
    T.eq("  with exactly package and action", 2, sent.getJSONObject("args").length());
    r = gate.execute(rec, "req-island-0003", IslandExec.APP_PERMISSION,
        new JSONObject().put("package", "com.example.chat").put("permission", "android.permission.CAMERA").put("state", "denied"), "x");
    T.eq("a permission change with package, runtime permission and state is sent", ActionGate.Verdict.SENT, r.verdict);
    r = gate.execute(rec, "req-island-0004", IslandExec.APPS_LIST, new JSONObject(), "x");
    T.eq("the list is sent with no arguments", ActionGate.Verdict.SENT, r.verdict);
    T.eq("  three requests", 3, rec.sent.size());

    T.eq("bad freeze arguments are refused before sending", 5, refused(gate, rec, IslandExec.APP_SET,
        new JSONObject().put("package", "com.example.chat").put("action", "clone"),
        new JSONObject().put("package", "com.example.chat"),
        new JSONObject().put("package", "com.victorious.launch").put("action", "hide"),
        new JSONObject().put("package", "com.example.chat; id").put("action", "hide"),
        new JSONObject().put("package", "com.example.chat").put("action", "hide").put("user", "10")));
    T.eq("bad permission arguments are refused before sending", 4, refused(gate, rec, IslandExec.APP_PERMISSION,
        new JSONObject().put("package", "com.example.chat").put("permission", "android.permission.WRITE_SECURE_SETTINGS").put("state", "granted"),
        new JSONObject().put("package", "com.example.chat").put("permission", "android.permission.CAMERA").put("state", "on"),
        new JSONObject().put("package", "com.example.chat").put("permission", "android.permission.CAMERA"),
        new JSONObject().put("package", "com.example.chat").put("permission", "CAMERA").put("state", "denied")));
    T.eq("the list refuses arguments", 1, refused(gate, rec, IslandExec.APPS_LIST, new JSONObject().put("package", "x.y")));
    T.eq("  still three requests", 3, rec.sent.size());

    T.check("a bot needs its own Island switches too", gate.preview(IslandExec.APP_SET, 7).verdict == ActionGate.Verdict.REFUSED);
    BotAppAccess.setAppAllowed(kv, 7, "island", true);
    BotAppAccess.setTaskAllowed(kv, 7, IslandExec.APP_SET, true);
    T.check("  and is allowed once both are on", gate.preview(IslandExec.APP_SET, 7).allowed());
    T.check("  only for the task turned on", !gate.preview(IslandExec.APP_PERMISSION, 7).allowed());
    T.eq("Island is labelled for the owner", "VictorLaunch Island", BotAppAccess.appLabel("island"));
    T.check("the confirmation names the app and the change", IslandExec.describe(IslandExec.APP_SET, freeze).contains("freeze app “com.example.chat”"));
    T.done();
  }
}
