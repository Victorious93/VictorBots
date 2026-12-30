import com.victorious.bots.*;
import java.util.*;

/**
 * Roadmap "DroidCommand action results for teams" (display of attempted / executed / unverified / failed /
 * cancelled). Walks every job state, for both backends and both state sources, and pins that the team words never
 * overstate: only a COMPLETED job reported by a backend reads "Confirmed", a local or unanswered job never reads
 * as done, and no word claims "verified" or "success". Test only; no source change.
 */
public final class TeamJobsStateMatrixTest {
  static Jobs.Job job(Jobs.State s, String backend, String source) {
    Jobs.Job j = new Jobs.Job();
    j.title = "Job";
    j.bot = 1;
    j.profile = 2;
    j.backend = backend;
    j.state = s;
    j.stateSource = source;
    j.tool = "device.apps.list";
    return j;
  }

  public static void main(String[] a) {
    Map<Long, String> bots = new HashMap<>();
    bots.put(1L, "Ada");
    Map<Long, String> devs = new HashMap<>();
    devs.put(2L, "Pixel");
    for (Jobs.State s : Jobs.State.values()) {
      for (String backend : new String[] {"DCA", "PC"}) {
        for (String source : new String[] {"backend", "local", null}) {
          Jobs.Job j = job(s, backend, source);
          String all = TeamJobs.line(j, bots) + " | " + TeamJobs.evidence(j) + " | " + TeamJobs.approval(j) + " | " + TeamJobs.binding(j, bots, devs) + " | " + TeamJobs.action(j);
          String low = all.toLowerCase(Locale.ROOT);
          String tag = s + "/" + backend + "/" + source;
          T.check(tag + ": evidence is never blank", !TeamJobs.evidence(j).isEmpty());
          T.check(tag + ": approval is never blank", !TeamJobs.approval(j).isEmpty());
          T.check(tag + ": never claims verified or success", !low.contains("verified") && !low.contains("success"));
          boolean confirmed = TeamJobs.evidence(j).startsWith("Confirmed by");
          T.check(tag + ": Confirmed only for a backend-reported completion", confirmed == (s == Jobs.State.COMPLETED && "backend".equals(source)));
          if (s == Jobs.State.COMPLETED && !"backend".equals(source)) T.check(tag + ": a local completion says not confirmed", TeamJobs.evidence(j).contains("Not confirmed"));
          boolean waiting = !TeamJobs.waiting(Collections.singletonList(j)).isEmpty();
          boolean expectWaiting = s == Jobs.State.SUBMITTING || s == Jobs.State.QUEUED || s == Jobs.State.RUNNING || s == Jobs.State.AWAITING_APPROVAL || s == Jobs.State.UNKNOWN;
          T.check(tag + ": waiting matches the sent, not-final states", waiting == expectWaiting);
          if (s == Jobs.State.PROPOSED || s == Jobs.State.DRAFT) T.check(tag + ": an unsent job says nothing was sent", TeamJobs.approval(j).contains("Nothing was sent"));
          else T.check(tag + ": a sent job says you sent it", TeamJobs.approval(j).contains("you sent it"));
        }
      }
    }
    T.check("UNKNOWN always says it was not repeated", TeamJobs.evidence(job(Jobs.State.UNKNOWN, "DCA", "local")).contains("not repeated"));
    T.done();
  }
}
