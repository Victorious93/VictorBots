import com.victorious.bots.*;
import org.json.JSONObject;

/**
 * Roadmap "DroidCommand action results for teams": a late, duplicate or conflicting receipt can never
 * move a finished job, and a missing receipt never completes one. Behaviour pin only; no production change.
 */
public final class DcaExecReplayTest {
  private static String receipt(String outcome, String output) {
    return "{\"v\":1,\"ok\":true,\"known\":true,\"request_id\":\"req-0009-abcd\",\"outcome\":\"" + outcome + "\",\"detail\":\"d\",\"output\":\"" + output + "\"}";
  }

  private static long sent(Jobs jobs, Fakes.Env e) throws Exception {
    long id = jobs.create("Apps", e.bot, 0, 0, "DCA", e.dca, "device.apps.list", new JSONObject(), 0, 0);
    jobs.markSubmitting(id);
    return id;
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Jobs jobs = new Jobs(e.db);

    // Duplicate "executed": second delivery changes nothing.
    long d = sent(jobs, e);
    T.eq("first executed receipt applies", true, DcaExecCodec.apply(jobs, d, DcaExecCodec.parse(receipt("executed", "com.a.app"))));
    String once = jobs.get(d).result;
    T.eq("duplicate executed receipt reports no change", false, DcaExecCodec.apply(jobs, d, DcaExecCodec.parse(receipt("executed", "com.a.app"))));
    T.eq("duplicate leaves the stored result alone", once, jobs.get(d).result);
    T.eq("still completed", Jobs.State.COMPLETED, jobs.get(d).state);

    // Late success after the owner's denial: stays cancelled, output never stored.
    long c = sent(jobs, e);
    DcaExecCodec.apply(jobs, c, DcaExecCodec.parse(receipt("denied", "")));
    T.eq("denied -> cancelled", Jobs.State.CANCELLED, jobs.get(c).state);
    T.eq("late executed after denial is ignored", false, DcaExecCodec.apply(jobs, c, DcaExecCodec.parse(receipt("executed", "late-secret-output"))));
    T.eq("cancelled stays cancelled", Jobs.State.CANCELLED, jobs.get(c).state);
    T.check("late output is not stored", !jobs.get(c).result.contains("late-secret-output"));

    // Late success after expiry.
    long x = sent(jobs, e);
    DcaExecCodec.apply(jobs, x, DcaExecCodec.parse(receipt("expired", "")));
    T.eq("late executed after expiry is ignored", false, DcaExecCodec.apply(jobs, x, DcaExecCodec.parse(receipt("executed", "late"))));
    T.eq("expired stays cancelled", Jobs.State.CANCELLED, jobs.get(x).state);

    // Conflicting receipts: a completed job is never rewritten as failed, a failed one never as completed.
    T.eq("failed after executed is ignored", false, DcaExecCodec.apply(jobs, d, DcaExecCodec.parse(receipt("failed", ""))));
    T.eq("executed job stays completed", Jobs.State.COMPLETED, jobs.get(d).state);
    long f = sent(jobs, e);
    DcaExecCodec.apply(jobs, f, DcaExecCodec.parse(receipt("failed", "")));
    T.eq("executed after failed is ignored", false, DcaExecCodec.apply(jobs, f, DcaExecCodec.parse(receipt("executed", "x"))));
    T.eq("failed job stays failed", Jobs.State.FAILED, jobs.get(f).state);

    // Disconnect after dispatch: no receipt (or an unusable one) leaves the job at 'sent'; recovery marks it unknown, never completed or resent.
    long m = sent(jobs, e);
    T.eq("unusable reply changes nothing", false, DcaExecCodec.apply(jobs, m, DcaExecCodec.parse("")));
    T.eq("job still only sent", Jobs.State.SUBMITTING, jobs.get(m).state);
    Jobs.recover(e.db);
    T.eq("process restart makes it unknown", Jobs.State.UNKNOWN, jobs.get(m).state);
    T.check("unknown job is not terminal-success", jobs.get(m).state != Jobs.State.COMPLETED);
    // A real receipt arriving afterwards (reconciliation) may still resolve it, once.
    T.eq("later executed receipt resolves unknown", true, DcaExecCodec.apply(jobs, m, DcaExecCodec.parse(receipt("executed", "ok"))));
    T.eq("and then it is final", false, DcaExecCodec.apply(jobs, m, DcaExecCodec.parse(receipt("failed", ""))));
    T.done();
  }
}
