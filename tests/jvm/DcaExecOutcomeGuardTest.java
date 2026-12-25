import com.victorious.bots.*;
import org.json.JSONObject;

/**
 * Roadmap "DroidCommand action results for teams": only a receipt that DroidCommand marks ok and known,
 * with the outcome word "executed", completes a job. Words that sound like success ("success", "verified",
 * "attempted", a model's own summary) and receipts that are not ok or not known never move a job. Behaviour pin only.
 */
public final class DcaExecOutcomeGuardTest {
  private static long sent(Jobs jobs, Fakes.Env e) throws Exception {
    long id = jobs.create("Apps", e.bot, 0, 0, "DCA", e.dca, "device.apps.list", new JSONObject(), 0, 0);
    jobs.markSubmitting(id);
    return id;
  }

  private static String receipt(boolean ok, boolean known, String outcome, String output) {
    return "{\"v\":1,\"ok\":" + ok + ",\"known\":" + known + ",\"request_id\":\"req-0010-abcd\",\"outcome\":\"" + outcome
        + "\",\"detail\":\"d\",\"output\":\"" + output + "\"}";
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Jobs jobs = new Jobs(e.db);

    String[] soundsLikeSuccess = {"success", "succeeded", "verified", "unverified", "attempted", "done", "ok", "completed", "EXECUTED-ish", ""};
    for (String word : soundsLikeSuccess) {
      long id = sent(jobs, e);
      T.eq("outcome '" + word + "' is not applied", false, DcaExecCodec.apply(jobs, id, DcaExecCodec.parse(receipt(true, true, word, "model says it worked"))));
      T.eq("outcome '" + word + "' leaves the job at sent", Jobs.State.SUBMITTING, jobs.get(id).state);
    }

    long notOk = sent(jobs, e);
    T.eq("executed with ok:false is not applied", false, DcaExecCodec.apply(jobs, notOk, DcaExecCodec.parse(receipt(false, true, "executed", "x"))));
    T.eq("ok:false leaves the job at sent", Jobs.State.SUBMITTING, jobs.get(notOk).state);

    long notKnown = sent(jobs, e);
    T.eq("executed with known:false is not applied", false, DcaExecCodec.apply(jobs, notKnown, DcaExecCodec.parse(receipt(true, false, "executed", "x"))));
    T.eq("known:false leaves the job at sent", Jobs.State.SUBMITTING, jobs.get(notKnown).state);

    // Upper-case outcome words are normalised by the parser, so they are still honest receipts.
    long upper = sent(jobs, e);
    T.eq("EXECUTED (upper case) is the same word", true, DcaExecCodec.apply(jobs, upper, DcaExecCodec.parse(receipt(true, true, "EXECUTED", "ok"))));
    T.eq("and completes the job", Jobs.State.COMPLETED, jobs.get(upper).state);

    // Restart after dispatch with only unrecognized receipts: unknown, never completed, never resent.
    Jobs.recover(e.db);
    T.eq("unrecognized receipts still become unknown on restart", Jobs.State.UNKNOWN, jobs.get(notOk).state);
    T.check("unknown is not completed", jobs.get(notOk).state != Jobs.State.COMPLETED);
    T.done();
  }
}
