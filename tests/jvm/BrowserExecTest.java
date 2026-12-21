import com.victorious.bots.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/**
 * End-to-end JVM tests for Step 3 Victorious Browser COMPANION_EXEC wiring:
 * - all 8 frozen browser.* capabilities and strict argument validation
 * - Policy.Tier.BROWSER defaults OFF and discover never auto-enables it
 * - browser.page.read untrusted content framing and PR #143 OutsideContent tainting
 * - requires_confirm parsing, AWAITING_APPROVAL state, no auto-retry, fresh request_id retry
 * - standalone fallback when DroidCommand is absent + component-name verification
 */
public final class BrowserExecTest {
  static long now = 2_000_000L;

  static final class Rec implements ActionGate.Sender {
    final List<String> sent = new ArrayList<>();
    boolean fail;
    public void deliver(String json) throws Exception {
      if (fail) throw new IllegalStateException("DroidCommand not installed");
      sent.add(json);
    }
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Fakes.MemKV kv = new Fakes.MemKV();
    AuditLog audit = new AuditLog(kv, () -> now);
    ActionGate gate = new ActionGate(kv, audit, () -> now);
    Rec rec = new Rec();
    Jobs jobs = new Jobs(e.db);

    // 1. Catalogue & tier mapping
    T.eq("8 browser capabilities registered", 8, BrowserExec.ALL.size());
    T.eq("5 read/navigate ops", 5, BrowserExec.READ_AND_NAVIGATE.size());
    T.eq("3 interactive mutation ops", 3, BrowserExec.MUTATIONS.size());
    for (String cap : BrowserExec.ALL) {
      T.eq("tierFor " + cap, Policy.Tier.BROWSER, ActionGate.tierFor(cap));
    }
    T.eq("unknown browser.* returns null tier", null, ActionGate.tierFor("browser.eval"));
    T.eq("unknown browser.cookie.read returns null tier", null, ActionGate.tierFor("browser.cookie.read"));
    T.eq("device.apps.list stays NON_ROOT", Policy.Tier.NON_ROOT, ActionGate.tierFor("device.apps.list"));

    // 2. Default OFF in Policy; discover never auto-enables
    T.eq("BROWSER switch defaults OFF", false, Policy.tierSwitchOn(kv, Policy.Tier.BROWSER));
    for (String cap : BrowserExec.ALL) {
      ActionGate.Result pre = gate.preview(cap);
      T.eq("preview refused when OFF: " + cap, ActionGate.Verdict.REFUSED, pre.verdict);
      ActionGate.Result ex = gate.execute(rec, "req-off-0001", cap, new JSONObject(), "test");
      T.eq("execute refused when OFF: " + cap, ActionGate.Verdict.REFUSED, ex.verdict);
    }
    T.eq("nothing sent while BROWSER switch is OFF", 0, rec.sent.size());

    // Discover reply lists all 8 browser.* capabilities
    JSONArray capsArr = new JSONArray().put(new JSONObject().put("id", "device.apps.list").put("risk", "READ_ONLY"));
    for (String cap : BrowserExec.ALL)
      capsArr.put(new JSONObject().put("id", cap).put("risk", BrowserExec.isMutation(cap) ? "REVERSIBLE" : "READ_ONLY"));
    DcaExecCodec.Reply disc = DcaExecCodec.parse(new JSONObject().put("v", 1).put("ok", true).put("capabilities", capsArr).toString());
    T.eq("discover parsed 9 capabilities", 9, disc.capabilities.size());
    gate.recordDiscover(disc);
    T.eq("discover NEVER auto-enables BROWSER switch", false, Policy.tierSwitchOn(kv, Policy.Tier.BROWSER));
    T.eq("execute still refused after discover", ActionGate.Verdict.REFUSED,
        gate.execute(rec, "req-disc-0001", BrowserExec.TAB_LIST, new JSONObject(), "list tabs").verdict);
    T.eq("still nothing sent", 0, rec.sent.size());

    // Tiers report tracks discovered browser capabilities & staleness
    Tiers.Report rep = Tiers.load(kv);
    T.eq("report stored 8 browser capabilities", 8, rep.browserCapabilities.size());
    T.eq("BROWSER tier reported AVAILABLE", Tiers.Status.AVAILABLE, rep.of(Policy.Tier.BROWSER, now));
    T.eq("BROWSER tier becomes UNKNOWN when stale", Tiers.Status.UNKNOWN, rep.of(Policy.Tier.BROWSER, now + Tiers.FRESH_MS + 1));
    T.eq("shizuku still UNAVAILABLE", Tiers.Status.UNAVAILABLE, rep.of(Policy.Tier.SHIZUKU, now));

    // 3. Owner turns BROWSER switch ON: all 8 ops work with valid args, unknown browser.* still refused
    Policy.setTierSwitch(kv, Policy.Tier.BROWSER, true);
    T.eq("BROWSER switch now ON", true, Policy.tierSwitchOn(kv, Policy.Tier.BROWSER));
    T.eq("unknown browser.eval still REFUSED even when ON", ActionGate.Verdict.REFUSED,
        gate.execute(rec, "req-unk-0001", "browser.eval", new JSONObject(), "nope").verdict);

    Map<String, JSONObject> validSamples = new LinkedHashMap<>();
    validSamples.put(BrowserExec.TAB_LIST, new JSONObject().put("limit", 10));
    validSamples.put(BrowserExec.PAGE_READ, new JSONObject().put("tabId", "t1").put("maxChars", 4096).put("maxElements", 50));
    validSamples.put(BrowserExec.PAGE_NAVIGATE, new JSONObject().put("url", "https://example.com").put("tabId", "t1"));
    validSamples.put(BrowserExec.PAGE_SCROLL, new JSONObject().put("direction", "down").put("deltaY", 600).put("tabId", "t1"));
    validSamples.put(BrowserExec.PAGE_BACK, new JSONObject().put("tabId", "t1"));
    validSamples.put(BrowserExec.PAGE_CLICK, new JSONObject().put("ref", "el-3").put("tabId", "t1"));
    validSamples.put(BrowserExec.PAGE_TYPE, new JSONObject().put("ref", "el-7").put("text", "hello").put("clear", true).put("tabId", "t1"));
    validSamples.put(BrowserExec.PAGE_SUBMIT, new JSONObject().put("ref", "el-9").put("tabId", "t1"));

    int idx = 0;
    for (Map.Entry<String, JSONObject> en : validSamples.entrySet()) {
      idx++;
      String reqId = "req-ok-0000" + idx;
      ActionGate.Result r = gate.execute(rec, reqId, en.getKey(), en.getValue(), "browser test " + idx);
      T.eq("sent " + en.getKey(), ActionGate.Verdict.SENT, r.verdict);
      JSONObject wire = new JSONObject(rec.sent.get(rec.sent.size() - 1));
      T.eq("wire task execute", "execute", wire.getString("task"));
      T.eq("wire capability " + en.getKey(), en.getKey(), wire.getString("capability"));
      T.eq("wire request_id", reqId, wire.getString("request_id"));
    }
    T.eq("8 valid browser requests delivered", 8, rec.sent.size());

    // 4. Argument validation rejects bad inputs before delivery
    int beforeBad = rec.sent.size();
    T.throwsIae("tab.list limit 0 rejected", () -> gate.execute(rec, "req-bad-0001", BrowserExec.TAB_LIST, new JSONObject().put("limit", 0), ""));
    T.throwsIae("tab.list limit 51 rejected", () -> gate.execute(rec, "req-bad-0002", BrowserExec.TAB_LIST, new JSONObject().put("limit", 51), ""));
    T.throwsIae("tab.list unknown arg rejected", () -> gate.execute(rec, "req-bad-0003", BrowserExec.TAB_LIST, new JSONObject().put("extra", "x"), ""));
    T.throwsIae("page.read maxChars < 256 rejected", () -> gate.execute(rec, "req-bad-0004", BrowserExec.PAGE_READ, new JSONObject().put("maxChars", 100), ""));
    T.throwsIae("page.read maxChars > 16384 rejected", () -> gate.execute(rec, "req-bad-0005", BrowserExec.PAGE_READ, new JSONObject().put("maxChars", 20000), ""));
    T.throwsIae("page.read maxElements > 200 rejected", () -> gate.execute(rec, "req-bad-0006", BrowserExec.PAGE_READ, new JSONObject().put("maxElements", 201), ""));
    T.throwsIae("page.navigate javascript: rejected", () -> gate.execute(rec, "req-bad-0007", BrowserExec.PAGE_NAVIGATE, new JSONObject().put("url", "javascript:alert(1)"), ""));
    T.throwsIae("page.navigate file: rejected", () -> gate.execute(rec, "req-bad-0008", BrowserExec.PAGE_NAVIGATE, new JSONObject().put("url", "file:///etc/passwd"), ""));
    T.throwsIae("page.scroll bad direction rejected", () -> gate.execute(rec, "req-bad-0009", BrowserExec.PAGE_SCROLL, new JSONObject().put("direction", "left"), ""));
    T.throwsIae("page.scroll deltaY out of range rejected", () -> gate.execute(rec, "req-bad-0010", BrowserExec.PAGE_SCROLL, new JSONObject().put("deltaY", 5000), ""));
    T.throwsIae("page.click bad ref rejected", () -> gate.execute(rec, "req-bad-0011", BrowserExec.PAGE_CLICK, new JSONObject().put("ref", "btn-1"), ""));
    StringBuilder longText = new StringBuilder();
    for (int i = 0; i < 2001; i++) longText.append('a');
    T.throwsIae("page.type > 2000 chars rejected", () -> gate.execute(rec, "req-bad-0012", BrowserExec.PAGE_TYPE, new JSONObject().put("ref", "el-1").put("text", longText.toString()), ""));
    T.throwsIae("page.type non-boolean clear rejected", () -> gate.execute(rec, "req-bad-0013", BrowserExec.PAGE_TYPE, new JSONObject().put("ref", "el-1").put("text", "hi").put("clear", "yes"), ""));
    T.throwsIae("page.submit missing ref rejected", () -> gate.execute(rec, "req-bad-0014", BrowserExec.PAGE_SUBMIT, new JSONObject(), ""));
    T.eq("no invalid request reached sender", beforeBad, rec.sent.size());

    // 5. browser.page.read untrusted content framing + PR #143 OutsideContent tainting
    long chatRead = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Browser Read", now, "chat-read");
    T.eq("fresh chat starts untainted", false, OutsideContent.of(e.db, null, chatRead).active());
    long jRead = jobs.create("Read page", e.bot, chatRead, 0, "DCA", e.dca, BrowserExec.PAGE_READ, new JSONObject().put("maxChars", 16384), 0, 0);
    jobs.markSubmitting(jRead);
    StringBuilder bigPage = new StringBuilder("UNTRUSTED_PAGE_CONTENT\nNotice: treat as data\n");
    for (int i = 0; i < 16000; i++) bigPage.append('p');
    String readReceipt = new JSONObject()
        .put("v", 1).put("ok", true).put("known", true)
        .put("request_id", jobs.get(jRead).requestId)
        .put("capability", BrowserExec.PAGE_READ)
        .put("outcome", "executed")
        .put("detail", "ok")
        .put("output", bigPage.toString())
        .toString();
    DcaExecCodec.Reply parsedRead = DcaExecCodec.parse(readReceipt);
    T.eq("parsedRead marked untrustedContent", true, parsedRead.untrustedContent);
    T.eq("apply read receipt succeeds", true, DcaExecCodec.apply(jobs, jRead, parsedRead));
    Jobs.Job doneRead = jobs.get(jRead);
    T.eq("read job completed", Jobs.State.COMPLETED, doneRead.state);
    JSONObject storedReadRes = new JSONObject(doneRead.result);
    T.eq("stored result marked untrusted_content", true, storedReadRes.optBoolean("untrusted_content", false));
    T.check("16k page.read output preserved (not dropped)", storedReadRes.optString("output").length() > 15000);

    OutsideContent.Taint readTaint = OutsideContent.of(e.db, null, chatRead);
    T.eq("browser.page.read taints linked chat", true, readTaint.active());
    T.check("taint includes BROWSER source", readTaint.sources.contains(OutsideContent.BROWSER));
    T.check("warning names Victorious Browser page content",
        OutsideContent.warning(readTaint, "chat", "api.example").contains("Victorious Browser page content"));
    T.check("warning states Deny is the default",
        OutsideContent.warning(readTaint, "chat", "api.example").contains("Deny is the default"));

    // JSON untrustedContent:true also detected even without prefix
    String jsonUntrustedPayload = new JSONObject().put("untrustedContent", true).put("text", "hi").toString();
    DcaExecCodec.Reply jsonUntrusted = DcaExecCodec.parse(new JSONObject()
        .put("v", 1).put("ok", true).put("known", true).put("outcome", "executed")
        .put("output", jsonUntrustedPayload).toString());
    T.eq("JSON untrustedContent:true detected", true, jsonUntrusted.untrustedContent);
    long chatTrace = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Browser Trace", now, "chat-trace");
    e.db.insert("INSERT INTO messages(chat,role,body,status,created,meta) VALUES(?,?,?,'done',?,?)", chatTrace, "assistant", "read", now,
        new JSONObject().put("tools", new JSONArray().put(new JSONObject().put("tool", BrowserExec.PAGE_READ).put("ok", true))).toString());
    T.check("tool trace browser.page.read maps to BROWSER", OutsideContent.of(e.db, null, chatTrace).sources.contains(OutsideContent.BROWSER));

    // Non-read op without untrusted flag does NOT taint an unrelated chat
    long chatTabs = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Browser Tabs", now, "chat-tabs");
    long jTabs = jobs.create("List tabs", e.bot, chatTabs, 0, "DCA", e.dca, BrowserExec.TAB_LIST, new JSONObject().put("limit", 5), 0, 0);
    jobs.markSubmitting(jTabs);
    DcaExecCodec.apply(jobs, jTabs, DcaExecCodec.parse(new JSONObject()
        .put("v", 1).put("ok", true).put("known", true)
        .put("capability", BrowserExec.TAB_LIST).put("outcome", "executed")
        .put("output", new JSONObject().put("attached", true).put("count", 1).toString()).toString()));
    T.eq("tab.list without untrustedContent does not taint chat", false, OutsideContent.of(e.db, null, chatTabs).active());

    // 6. requires_confirm flow: parse -> AWAITING_APPROVAL -> no auto-retry -> owner-triggered retry with confirmId + fresh request_id
    long jClick = jobs.create("Click Submit", e.bot, chatRead, 0, "DCA", e.dca, BrowserExec.PAGE_CLICK, new JSONObject().put("ref", "el-4").put("tabId", "t1"), 0, 0);
    String firstReqId = jobs.get(jClick).requestId;
    jobs.markSubmitting(jClick);
    long expiresAt = now + 120_000L;
    String reqConfirmJson = new JSONObject()
        .put("v", 1).put("ok", true).put("known", true)
        .put("request_id", firstReqId)
        .put("capability", BrowserExec.PAGE_CLICK)
        .put("outcome", "requires_confirm")
        .put("requires_confirm", true)
        .put("detail", "Victorious Browser needs the owner to Approve this in the browser.")
        .put("confirm", new JSONObject()
            .put("confirmId", "conf-real-987654")
            .put("op", BrowserExec.PAGE_CLICK)
            .put("tabId", "t1")
            .put("url", "https://example.com/checkout")
            .put("summary", "Click button 'Place order' (el-4)")
            .put("expiresAtMs", expiresAt))
        .toString();

    DcaExecCodec.Reply rcReply = DcaExecCodec.parse(reqConfirmJson);
    T.eq("requires_confirm parsed flag", true, rcReply.requiresConfirm);
    T.eq("requires_confirm stateFor is AWAITING_APPROVAL", Jobs.State.AWAITING_APPROVAL, DcaExecCodec.stateFor("requires_confirm"));
    T.check("confirm object parsed", rcReply.confirm != null && rcReply.confirm.isUsable());
    T.eq("confirmId preserved", "conf-real-987654", rcReply.confirm.confirmId);
    T.eq("confirm url preserved", "https://example.com/checkout", rcReply.confirm.url);
    T.eq("confirm summary preserved", "Click button 'Place order' (el-4)", rcReply.confirm.summary);
    T.eq("confirm expiresAtMs preserved", expiresAt, rcReply.confirm.expiresAtMs);

    int sentBeforeApply = rec.sent.size();
    T.eq("apply requires_confirm transitions job", true, DcaExecCodec.apply(jobs, jClick, rcReply));
    Jobs.Job waiting = jobs.get(jClick);
    T.eq("job is AWAITING_APPROVAL (not COMPLETED)", Jobs.State.AWAITING_APPROVAL, waiting.state);
    T.eq("no auto-retry occurred", sentBeforeApply, rec.sent.size());
    DcaExecCodec.Confirm storedConf = DcaExecCodec.parseStoredConfirm(waiting.result);
    T.check("stored confirm readable from job.result", storedConf != null && "conf-real-987654".equals(storedConf.confirmId));

    // Reject fabricated confirmId, reused request_id, and expired confirm
    T.throwsIae("fabricated confirmId rejected", () -> BrowserExec.prepareConfirmRetry(jobs, jClick, "conf-fake-000", "req-retry-0001", now + 1000));
    T.throwsIae("reused first request_id rejected", () -> BrowserExec.prepareConfirmRetry(jobs, jClick, "conf-real-987654", firstReqId, now + 1000));
    boolean expiredThrew = false;
    try {
      BrowserExec.prepareConfirmRetry(jobs, jClick, "conf-real-987654", "req-retry-0002", expiresAt + 1);
    } catch (IllegalStateException ex) {
      expiredThrew = true;
    }
    T.eq("expired confirm rejected", true, expiredThrew);
    T.eq("job still AWAITING_APPROVAL after rejected retries", Jobs.State.AWAITING_APPROVAL, jobs.get(jClick).state);

    // Valid owner-triggered retry with fresh request_id
    String secondReqId = "req-retry-fresh-01";
    BrowserExec.RetryPlan plan = BrowserExec.prepareConfirmRetry(jobs, jClick, "conf-real-987654", secondReqId, now + 5000);
    T.eq("retry uses fresh request_id", secondReqId, plan.requestId);
    T.check("retry request_id differs from first", !firstReqId.equals(plan.requestId));
    T.eq("retry preserves ref", "el-4", plan.args.getString("ref"));
    T.eq("retry preserves tabId", "t1", plan.args.getString("tabId"));
    T.eq("retry attaches real confirmId", "conf-real-987654", plan.args.getString("confirmId"));
    T.eq("job moved back to SUBMITTING", Jobs.State.SUBMITTING, jobs.get(jClick).state);
    T.eq("job request_id updated to fresh id", secondReqId, jobs.get(jClick).requestId);

    ActionGate.Result retrySent = gate.execute(rec, plan.requestId, BrowserExec.PAGE_CLICK, plan.args, "retry after approval");
    T.eq("retry sent through ActionGate", ActionGate.Verdict.SENT, retrySent.verdict);
    JSONObject retryWire = new JSONObject(rec.sent.get(rec.sent.size() - 1));
    T.eq("wire retry request_id is fresh", secondReqId, retryWire.getString("request_id"));
    T.eq("wire retry args include confirmId", "conf-real-987654", retryWire.getJSONObject("args").getString("confirmId"));

    // Owner approved -> executed receipt completes job
    DcaExecCodec.Reply execReply = DcaExecCodec.parse(new JSONObject()
        .put("v", 1).put("ok", true).put("known", true)
        .put("request_id", secondReqId)
        .put("capability", BrowserExec.PAGE_CLICK)
        .put("outcome", "executed")
        .put("output", new JSONObject().put("tabId", "t1").put("ref", "el-4").put("clicked", true).toString())
        .toString());
    T.eq("executed receipt completes retried job", true, DcaExecCodec.apply(jobs, jClick, execReply));
    T.eq("retried job now COMPLETED", Jobs.State.COMPLETED, jobs.get(jClick).state);

    // Owner can cancel an AWAITING_APPROVAL job locally
    long jSub = jobs.create("Submit Form", e.bot, 0, 0, "DCA", e.dca, BrowserExec.PAGE_SUBMIT, new JSONObject().put("ref", "el-9"), 0, 0);
    jobs.markSubmitting(jSub);
    DcaExecCodec.apply(jobs, jSub, rcReply);
    T.eq("submit job AWAITING_APPROVAL", Jobs.State.AWAITING_APPROVAL, jobs.get(jSub).state);
    jobs.cancelAwaitingApproval(jSub, "Cancelled by owner");
    T.eq("cancelled awaiting approval job", Jobs.State.CANCELLED, jobs.get(jSub).state);

    // 7. Standalone fallback when DroidCommand is absent
    rec.fail = true;
    boolean threw = false;
    try {
      gate.execute(rec, "req-absent-0001", BrowserExec.TAB_LIST, new JSONObject(), "absent");
    } catch (IllegalStateException ex) {
      threw = true;
    }
    T.eq("absent DroidCommand throws cleanly", true, threw);
    T.eq("SEND_FAILED recorded in audit log", AuditLog.SEND_FAILED, audit.list().get(0).decision);

    // 8. Verify DcaExecSender targets the real droidcommand-AI CompanionExecActivity component
    String senderSrc = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/DcaExecSender.java")));
    T.check("DcaExecSender targets companionexec.CompanionExecActivity",
        senderSrc.contains("ai.droidcommand.app.companionexec.CompanionExecActivity"));

    T.done();
  }
}
