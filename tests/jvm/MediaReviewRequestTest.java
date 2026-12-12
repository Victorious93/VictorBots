import com.victorious.bots.*;
import java.util.*;

/**
 * MediaReviewRequest: constructor limits, the exact arguments sent, and the step state machine
 * (not_sent keeps the request retryable, an uncertain outcome becomes receipt-only, a finished request never repeats).
 */
public final class MediaReviewRequestTest {
  static final String CONV = "a".repeat(32);
  static final String ROOT = "content://com.android.externalstorage.documents/tree/primary%3APictures";

  static CommsCodec.SharedEntry entry(String name, String mime, long size, boolean directory) {
    org.json.JSONObject e = new org.json.JSONObject().put("ref", ROOT + "/document/primary%3APictures%2F" + name)
        .put("name", name).put("mime", mime).put("size", size).put("directory", directory);
    org.json.JSONObject m = new org.json.JSONObject().put("v", 1).put("ok", true).put("state", "completed")
        .put("result", new org.json.JSONObject().put("conversation", CONV).put("folder_ref", ROOT).put("truncated", false)
            .put("entries", new org.json.JSONArray().put(e)));
    return CommsCodec.sharedListing(CommsCodec.parse(m.toString()), CONV, ROOT).entries.get(0);
  }

  /** A client whose transport answers from a script (one entry per exchange) and records every request. */
  static final class Script {
    final List<org.json.JSONObject> calls = new ArrayList<>();
    final List<Object> replies = new ArrayList<>();
    CommsClient client() {
      return new CommsClient((json, timeout) -> {
        org.json.JSONObject o = new org.json.JSONObject(json);
        calls.add(o);
        Object r = replies.get(calls.size() - 1);
        if (r instanceof Exception) throw (Exception) r;
        return ((String) r).replace("$ID", o.getString("request_id"));
      });
    }
  }

  static String state(String s, boolean ok) {
    return "{\"v\":1,\"ok\":" + ok + ",\"state\":\"" + s + "\",\"request_id\":\"$ID\"}";
  }

  public static void main(String[] a) throws Exception {
    CommsCodec.SharedEntry jpg = entry("a.jpg", "image/jpeg", 100, false);

    // ---- constructor ----
    T.check("valid request builds", new MediaReviewRequest(CONV, jpg, "caption", "bot-a") != null);
    T.check("empty caption is allowed", new MediaReviewRequest(CONV, jpg, "", "bot-a") != null);
    T.check("1600-character caption is allowed", new MediaReviewRequest(CONV, jpg, "x".repeat(1600), null) != null);
    T.throwsIae("1601-character caption refused", () -> new MediaReviewRequest(CONV, jpg, "x".repeat(1601), "b"));
    T.throwsIae("null caption refused", () -> new MediaReviewRequest(CONV, jpg, null, "b"));
    T.throwsIae("null conversation refused", () -> new MediaReviewRequest(null, jpg, "c", "b"));
    T.throwsIae("short conversation id refused", () -> new MediaReviewRequest("abc", jpg, "c", "b"));
    T.throwsIae("uppercase conversation id refused", () -> new MediaReviewRequest("A".repeat(32), jpg, "c", "b"));
    T.throwsIae("null entry refused", () -> new MediaReviewRequest(CONV, null, "c", "b"));
    T.throwsIae("folder refused", () -> new MediaReviewRequest(CONV, entry("d", "image/jpeg", 100, true), "c", "b"));
    T.throwsIae("unsupported type refused", () -> new MediaReviewRequest(CONV, entry("a.pdf", "application/pdf", 100, false), "c", "b"));
    T.throwsIae("empty file refused", () -> new MediaReviewRequest(CONV, entry("e.jpg", "image/jpeg", 0, false), "c", "b"));
    T.check("128 KiB file is the largest allowed", new MediaReviewRequest(CONV, entry("m.png", "image/png", 128 * 1024, false), "c", "b") != null);
    T.throwsIae("one byte over 128 KiB refused", () -> new MediaReviewRequest(CONV, entry("b.png", "image/png", 128 * 1024 + 1, false), "c", "b"));

    // ---- fresh request ----
    MediaReviewRequest fresh = new MediaReviewRequest(CONV, jpg, "hi", "bot-a");
    T.check("a new request can be checked", fresh.canCheck());
    T.check("a new request is not receipt-only", !fresh.receiptOnly());
    T.eq("no request id before the first step", null, fresh.requestId());

    // ---- first call: exact arguments, actor, approval mode ----
    Script s = new Script();
    s.replies.add(state("pending_approval", true));
    CommsClient c = s.client();
    fresh.step(c);
    org.json.JSONObject first = s.calls.get(0);
    T.eq("capability", "communications.send_mms", first.getString("capability"));
    org.json.JSONObject args = first.getJSONObject("args");
    T.eq("conversation sent", CONV, args.getString("conversation"));
    T.eq("attachment ref sent", jpg.ref, args.getString("attachment_ref"));
    T.eq("caption sent", "hi", args.getString("body"));
    T.eq("provider is mms", "mms", args.getString("provider"));
    T.eq("bot id carried", "bot-a", first.getJSONObject("actor").getString("bot_id"));
    T.eq("always approval mode", "approval", first.getJSONObject("actor").getString("mode"));
    T.eq("request id is remembered", first.getString("request_id"), fresh.requestId());
    T.check("pending approval can be checked again as a call", fresh.canCheck() && !fresh.receiptOnly());

    // pending again: still a call with the same id, nothing rebuilt
    s.replies.add(state("pending_approval", true));
    fresh.step(c);
    T.eq("second step re-sends as a call", "call", s.calls.get(1).getString("task"));
    T.eq("second step keeps the id", first.getString("request_id"), s.calls.get(1).getString("request_id"));
    T.eq("second step keeps the arguments", args.toString(), s.calls.get(1).getJSONObject("args").toString());

    // running -> receipt only, then refused ends it
    s.replies.add(state("running", true));
    fresh.step(c);
    T.check("running makes it receipt-only", fresh.receiptOnly());
    s.replies.add(state("refused", false));
    fresh.step(c);
    T.eq("running is followed by a receipt", "receipt", s.calls.get(3).getString("task"));
    T.check("refused ends the request", !fresh.canCheck());
    int before = s.calls.size();
    CommsCodec.Reply after = fresh.step(c);
    T.eq("a finished request is never sent again", before, s.calls.size());
    T.eq("and says so as not_sent", "not_sent", after.transport);

    // ---- not_sent keeps the request retryable and does not consume an id ----
    MediaReviewRequest notSent = new MediaReviewRequest(CONV, jpg, "hi", "bot-a");
    Script n = new Script();
    n.replies.add(new CommsClient.NotSentException("not installed"));
    n.replies.add(state("pending_approval", true));
    CommsClient nc = n.client();
    CommsCodec.Reply r1 = notSent.step(nc);
    T.eq("not installed is not_sent", "not_sent", r1.transport);
    T.check("not_sent leaves it a plain call", notSent.canCheck() && !notSent.receiptOnly());
    notSent.step(nc);
    T.eq("the retry keeps the same id", n.calls.get(0).getString("request_id"), n.calls.get(1).getString("request_id"));
    T.eq("the retry is a call, not a receipt", "call", n.calls.get(1).getString("task"));

    // ---- a lost reply to the FIRST call: receipt only, never a second call ----
    MediaReviewRequest lost = new MediaReviewRequest(CONV, jpg, "hi", "bot-a");
    Script l = new Script();
    l.replies.add(new CommsClient.NoReplyException("lost"));
    l.replies.add(state("running", true));
    l.replies.add(state("completed", true));
    CommsClient lc = l.client();
    lost.step(lc);
    T.check("no reply makes it receipt-only", lost.receiptOnly());
    lost.step(lc);
    T.eq("next step asks for the receipt", "receipt", l.calls.get(1).getString("task"));
    T.check("a running receipt stays receipt-only", lost.receiptOnly());
    lost.step(lc);
    T.eq("still a receipt", "receipt", l.calls.get(2).getString("task"));
    T.check("completed receipt finishes it", !lost.canCheck());
    T.eq("one id throughout", l.calls.get(0).getString("request_id"), l.calls.get(2).getString("request_id"));

    // ---- an unreadable receipt is not evidence that nothing ran ----
    MediaReviewRequest garbled = new MediaReviewRequest(CONV, jpg, "hi", null);
    Script g = new Script();
    g.replies.add(new CommsClient.NoReplyException("lost"));
    g.replies.add("not json at all");
    g.replies.add(state("pending_approval", true));
    CommsClient gc = g.client();
    garbled.step(gc);
    garbled.step(gc);
    T.check("unreadable receipt keeps it receipt-only", garbled.canCheck() && garbled.receiptOnly());
    garbled.step(gc);
    T.check("a non-final receipt state keeps it receipt-only", garbled.canCheck() && garbled.receiptOnly());
    T.eq("never re-sent as a call after the first", "receipt", g.calls.get(2).getString("task"));
    T.check("owner request (no bot) names no bot id", !g.calls.get(0).getJSONObject("actor").has("bot_id"));
    T.eq("owner request still claims only approval mode", "approval", g.calls.get(0).getJSONObject("actor").getString("mode"));

    // ---- a failed first call ends it ----
    MediaReviewRequest failed = new MediaReviewRequest(CONV, jpg, "hi", "bot-a");
    Script f = new Script();
    f.replies.add(state("failed", false));
    failed.step(f.client());
    T.check("failed first call ends the request", !failed.canCheck());

    T.done();
  }
}
