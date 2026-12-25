import com.victorious.bots.*;
import org.json.JSONObject;

/**
 * Roadmap "DroidCommand action results for teams": one dispatch at most per approval, and a missing or late report
 * can never put a sent job back to a state the owner could send again. For every state a job can reach after the
 * owner's Run tap, Jobs.markSubmitting refuses a second send, markNotSent (meant only for "nothing left this phone")
 * does not turn the job back into a draft, and a local cancel does not touch it. The one allowed way back to a draft
 * is a job still SUBMITTING that markNotSent says never left, and it can be sent once more only from there.
 * Behaviour pin only; no production change.
 */
public final class JobResendGuardTest {
  private static long sent(Jobs jobs, Fakes.Env e) {
    long id = jobs.create("Apps", e.bot, 0, 0, "DCA", e.dca, "device.apps.list", new JSONObject(), 0, 0);
    jobs.markSubmitting(id);
    return id;
  }

  private static void remote(Jobs jobs, long id, String state) {
    Jobs.Remote r = new Jobs.Remote();
    r.state = state;
    jobs.applyRemote(id, r);
  }

  /** Checks the three guards against a job that was already sent and sits in {@code want}. */
  private static void guarded(Jobs jobs, long id, Jobs.State want, boolean backToDraftIsAllowed) {
    String n = want.name();
    T.eq(n + ": job is in the state under test", want, jobs.get(id).state);
    T.throwsIae(n + ": a second send is refused", () -> jobs.markSubmitting(id));
    T.eq(n + ": the refused send changed nothing", want, jobs.get(id).state);
    jobs.cancelLocalDraft(id);
    T.eq(n + ": a local cancel does not touch a sent job", want, jobs.get(id).state);
    if (!backToDraftIsAllowed) {
      jobs.markNotSent(id, "late 'not sent' report");
      T.eq(n + ": a late 'not sent' report does not make it a draft again", want, jobs.get(id).state);
    }
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Jobs jobs = new Jobs(e.db);

    long queued = sent(jobs, e);
    remote(jobs, queued, "queued");
    guarded(jobs, queued, Jobs.State.QUEUED, false);

    long running = sent(jobs, e);
    remote(jobs, running, "running");
    guarded(jobs, running, Jobs.State.RUNNING, false);

    long waiting = sent(jobs, e);
    remote(jobs, waiting, "awaiting_approval");
    guarded(jobs, waiting, Jobs.State.AWAITING_APPROVAL, false);

    long done = sent(jobs, e);
    remote(jobs, done, "completed");
    guarded(jobs, done, Jobs.State.COMPLETED, false);

    long failed = sent(jobs, e);
    remote(jobs, failed, "failed");
    guarded(jobs, failed, Jobs.State.FAILED, false);

    long cancelled = sent(jobs, e);
    remote(jobs, cancelled, "cancelled");
    guarded(jobs, cancelled, Jobs.State.CANCELLED, false);

    long unknown = sent(jobs, e);
    jobs.markUnknown(unknown, "timed out after sending");
    guarded(jobs, unknown, Jobs.State.UNKNOWN, false);

    // SUBMITTING: a second Run tap is refused; only markNotSent (the request never left) reopens the draft, once.
    long sub = sent(jobs, e);
    guarded(jobs, sub, Jobs.State.SUBMITTING, true);
    jobs.markNotSent(sub, "refused before any connection");
    T.eq("SUBMITTING: 'never left' returns it to a draft", Jobs.State.DRAFT, jobs.get(sub).state);
    jobs.markSubmitting(sub);
    T.eq("a draft can be sent again", Jobs.State.SUBMITTING, jobs.get(sub).state);
    T.throwsIae("and the second send is refused again", () -> jobs.markSubmitting(sub));
    jobs.markNotSent(sub, "second report");
    jobs.markNotSent(sub, "third report");
    T.eq("repeated 'never left' reports leave it a draft", Jobs.State.DRAFT, jobs.get(sub).state);

    // A recovered restart makes SUBMITTING unknown; markNotSent after that is ignored too.
    long lost = sent(jobs, e);
    Jobs.recover(e.db);
    T.eq("restart makes a submitting job unknown", Jobs.State.UNKNOWN, jobs.get(lost).state);
    jobs.markNotSent(lost, "late");
    T.eq("a late 'not sent' after recovery is ignored", Jobs.State.UNKNOWN, jobs.get(lost).state);
    T.throwsIae("and it can never be sent again", () -> jobs.markSubmitting(lost));

    T.done();
  }
}
