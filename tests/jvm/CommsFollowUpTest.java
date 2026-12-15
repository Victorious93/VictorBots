import com.victorious.bots.*;
import java.util.*;

/**
 * Victorious Framework: CommsFollowUp state transitions that CommsGateTest does not pin. Each step is one owner tap; nothing
 * here may retry on its own, keep a stale request id after an answer, or let a no-reply outcome be read as "still waiting".
 */
public final class CommsFollowUpTest {
  static final String CAP = "communications.list_conversations";
  static final List<org.json.JSONObject> calls = new ArrayList<>();
  static String reply = "";
  static String failure = ""; // "", "not_sent" or "no_reply"

  static CommsClient client() {
    return new CommsClient((json, timeout) -> {
      org.json.JSONObject o = new org.json.JSONObject(json);
      calls.add(o);
      if ("not_sent".equals(failure)) throw new CommsClient.NotSentException("busy or not installed");
      if ("no_reply".equals(failure)) throw new CommsClient.NoReplyException("lost");
      return reply.replace("$ID", o.getString("request_id"));
    });
  }

  static String pending() { return "{\"v\":1,\"ok\":true,\"state\":\"pending_approval\",\"request_id\":\"$ID\"}"; }
  static String running() { return "{\"v\":1,\"ok\":true,\"state\":\"running\",\"request_id\":\"$ID\",\"job_id\":\"j1\"}"; }

  static void reset(String r) { calls.clear(); reply = r; failure = ""; }

  public static void main(String[] a) throws Exception {
    CommsClient c = client();
    Map<String, String> args = new LinkedHashMap<>();
    args.put("limit", "10");

    // A fresh follow-up waits for nothing and its first call is a plain call.
    CommsFollowUp f = new CommsFollowUp();
    T.eq("nothing waits at the start", null, f.waitingId());

    // not_sent (nothing left the app) leaves a waiting request exactly as it was.
    reset(pending());
    f.ask(c, CAP, args, null, "r");
    String id1 = f.waitingId();
    T.check("pending is remembered", id1 != null && id1.equals(calls.get(0).getString("request_id")));
    failure = "not_sent";
    CommsCodec.Reply ns = f.ask(c, CAP, args, null, "r");
    T.eq("not_sent is reported as such", "not_sent", ns.transport);
    T.eq("not_sent keeps the waiting id", id1, f.waitingId());
    failure = "";
    reply = running();
    f.ask(c, CAP, args, null, "r");
    T.eq("the next tap after not_sent still re-sends the same id", id1, calls.get(calls.size() - 1).getString("request_id"));
    T.eq("and it was a call, not a receipt", "call", calls.get(calls.size() - 1).getString("task"));

    // not_sent while running keeps "running": the next successful tap is still a receipt.
    failure = "not_sent";
    f.ask(c, CAP, args, null, "r");
    T.eq("not_sent while running keeps the id", id1, f.waitingId());
    failure = "";
    reply = "{\"v\":1,\"ok\":true,\"state\":\"completed\",\"request_id\":\"$ID\",\"result\":{}}";
    f.ask(c, CAP, args, null, "r");
    T.eq("still a receipt after a not_sent while running", "receipt", calls.get(calls.size() - 1).getString("task"));
    T.eq("of the same request", id1, calls.get(calls.size() - 1).getString("request_id"));
    T.eq("completion clears the wait", null, f.waitingId());

    // no_reply (it may have run) is never "still waiting"; the next tap is a new request, not a hidden re-send.
    reset(pending());
    f.ask(c, CAP, args, null, "r");
    String id2 = f.waitingId();
    T.check("pending again", id2 != null);
    failure = "no_reply";
    CommsCodec.Reply nr = f.ask(c, CAP, args, null, "r");
    T.eq("no_reply is reported as such", "no_reply", nr.transport);
    T.eq("no_reply clears the waiting id", null, f.waitingId());
    failure = "";
    reply = pending();
    f.ask(c, CAP, args, null, "r");
    T.check("after no_reply the next call uses a fresh id", !id2.equals(calls.get(calls.size() - 1).getString("request_id")));

    // A refusal or an unparseable reply drops the wait instead of keeping a dead id.
    reset(pending());
    f.ask(c, CAP, args, null, "r");
    T.check("waiting before the refusal", f.waitingId() != null);
    reply = "{\"v\":1,\"ok\":false,\"code\":\"denied\",\"request_id\":\"$ID\"}";
    f.ask(c, CAP, args, null, "r");
    T.eq("a refusal clears the wait", null, f.waitingId());
    reply = pending();
    f.ask(c, CAP, args, null, "r");
    reply = "not json at all";
    f.ask(c, CAP, args, null, "r");
    T.eq("an unparseable reply clears the wait", null, f.waitingId());

    // A different capability never inherits another capability's waiting id.
    reset(pending());
    f.ask(c, CAP, args, null, "r");
    String idCap = f.waitingId();
    f.ask(c, "communications.list_shared_files", args, null, "r");
    T.check("another capability uses its own id", !idCap.equals(calls.get(1).getString("request_id")));

    // Null and empty arguments are the same request; the caller's map is copied, not retained.
    reset(pending());
    CommsFollowUp g = new CommsFollowUp();
    g.ask(c, CAP, null, null, "r");
    String idNull = g.waitingId();
    g.ask(c, CAP, new HashMap<String, String>(), null, "r");
    T.eq("null and empty arguments are the same request", idNull, calls.get(1).getString("request_id"));
    Map<String, String> mutable = new LinkedHashMap<>();
    mutable.put("limit", "5");
    CommsFollowUp h = new CommsFollowUp();
    h.ask(c, CAP, mutable, null, "r");
    String idMut = h.waitingId();
    mutable.put("limit", "50");
    h.ask(c, CAP, mutable, null, "r");
    T.check("editing the caller's map afterwards makes it a different request", !idMut.equals(calls.get(calls.size() - 1).getString("request_id")));
    T.check("the gate is released after every step", !CommsClient.busy());
    T.done();
  }
}
