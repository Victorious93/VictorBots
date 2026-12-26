import com.victorious.bots.*;
import org.json.JSONObject;

/**
 * Roadmap "Victorious Continuity": a synthetic conversation hands three steps to DroidCommand. One hits a missing
 * (unavailable) model, one an expired grant, one loses its receipt. Only a confirmed "executed" receipt shows
 * success; each step stays tied to its source chat and message, nothing is dispatched twice, and a model summary in
 * the receipt text cannot complete a step. Behaviour pin only; no production change.
 */
public final class ContinuityHandoffReceiptTest {
  private static long CHAT, MSG;

  private static long step(Jobs jobs, Fakes.Env e, String title) {
    long id = jobs.create(title, e.bot, CHAT, MSG, "DCA", e.dca, "device.apps.list", new JSONObject(), 0, 0);
    jobs.markSubmitting(id);
    return id;
  }

  private static String receipt(String outcome, boolean ok, String detail, String output) {
    return "{\"v\":1,\"ok\":" + ok + ",\"known\":true,\"request_id\":\"req-1\",\"outcome\":\"" + outcome
        + "\",\"detail\":\"" + detail + "\",\"output\":\"" + output + "\"}";
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Jobs jobs = new Jobs(e.db);
    // Source conversation, written with the same SQL as Store.newChat / Store.message.
    CHAT = e.db.insert("INSERT INTO chats(bot,title,created,uid) VALUES(?,?,?,?)", e.bot, "Handoff source", 1L, "chat-uid-1");
    MSG = e.db.insert("INSERT INTO messages(chat,role,body,status,created,author,meta) VALUES(?,?,?,?,?,?,?)",
        CHAT, "user", "list my apps", "done", 1L, 0L, "{}");

    long missingModel = step(jobs, e, "Needs a pinned model");
    long expiredGrant = step(jobs, e, "Grant ran out");
    long dropped = step(jobs, e, "Receipt lost");
    long confirmed = step(jobs, e, "Confirmed");
    T.eq("four steps, none duplicated", 4, jobs.list(50).size());

    // Missing model: a refusal that talks about success is still a failure.
    DcaExecCodec.apply(jobs, missingModel, DcaExecCodec.parse(receipt("refused", true,
        "pinned model unavailable; task completed successfully elsewhere", "all done, verified")));
    T.eq("missing model fails", Jobs.State.FAILED, jobs.get(missingModel).state);
    T.check("missing model never shows completed", jobs.get(missingModel).state != Jobs.State.COMPLETED);

    // Expired grant: cancelled, and a late "executed" cannot revive it.
    DcaExecCodec.apply(jobs, expiredGrant, DcaExecCodec.parse(receipt("expired", true, "grant expired", "")));
    T.eq("expired grant cancels", Jobs.State.CANCELLED, jobs.get(expiredGrant).state);
    T.eq("late executed after expiry is ignored", false,
        DcaExecCodec.apply(jobs, expiredGrant, DcaExecCodec.parse(receipt("executed", true, "", "late"))));
    T.eq("still cancelled", Jobs.State.CANCELLED, jobs.get(expiredGrant).state);

    // Dropped receipt: unusable replies change nothing; a restart makes it unknown, not success, not resendable.
    T.eq("empty reply changes nothing", false, DcaExecCodec.apply(jobs, dropped, DcaExecCodec.parse("")));
    T.eq("ok:false 'executed' is not a receipt", false,
        DcaExecCodec.apply(jobs, dropped, DcaExecCodec.parse(receipt("executed", false, "", "x"))));
    T.eq("still only submitting", Jobs.State.SUBMITTING, jobs.get(dropped).state);
    Jobs.recover(e.db);
    T.eq("dropped receipt becomes unknown", Jobs.State.UNKNOWN, jobs.get(dropped).state);
    T.throwsIae("an unknown step is not sent again", () -> jobs.markSubmitting(dropped));

    // Only the confirmed receipt shows success.
    T.eq("confirmed receipt applies", true,
        DcaExecCodec.apply(jobs, confirmed, DcaExecCodec.parse(receipt("executed", true, "d", "com.a.app"))));
    int completed = 0;
    for (Jobs.Job j : jobs.list(50)) if (j.state == Jobs.State.COMPLETED) completed++;
    T.eq("exactly one step completed", 1, completed);
    T.eq("and it is the confirmed one", Jobs.State.COMPLETED, jobs.get(confirmed).state);

    // Source chat and message stay attached to every step; the count never grew.
    for (long id : new long[] {missingModel, expiredGrant, dropped, confirmed}) {
      T.eq("step " + id + " keeps its source chat", CHAT, jobs.get(id).chat);
    }
    T.eq("still four steps after all receipts", 4, jobs.list(50).size());
    T.eq("source chat is untouched", 1L, e.db.count("SELECT COUNT(*) n FROM chats WHERE id=?", CHAT));
    T.eq("source message is untouched", 1L, e.db.count("SELECT COUNT(*) n FROM messages WHERE id=? AND body='list my apps' AND status='done'", MSG));
    T.done();
  }
}
