import com.victorious.bots.*;
import java.util.*;

/**
 * Test only, no source change. Roadmap "Bind a delegated step": the words a team chat shows about a job (its line,
 * evidence, binding, approval and the Stop summary) come from the title, state, backend and run id. A job's arguments,
 * its result, its error text and its internal ids can hold prompts, paths or secrets, so none of them may appear.
 */
public final class TeamJobsNoPayloadTest {
  private static final String[] SECRETS = {"ARGS-SECRET-31", "RESULT-SECRET-32", "ERROR-SECRET-33", "UID-SECRET-34", "REQ-SECRET-35", "TOOL-SECRET-36"};

  private static Jobs.Job job(Jobs.State state, String backend, String source, String remoteId) {
    Jobs.Job j = new Jobs.Job();
    j.id = 5;
    j.bot = 1;
    j.profile = 2;
    j.title = "Safe title";
    j.state = state;
    j.backend = backend;
    j.stateSource = source;
    j.remoteId = remoteId;
    j.args = "{\"prompt\":\"" + SECRETS[0] + "\"}";
    j.result = "{\"out\":\"" + SECRETS[1] + "\"}";
    j.error = SECRETS[2];
    j.uid = SECRETS[3];
    j.requestId = SECRETS[4];
    j.tool = SECRETS[5];
    return j;
  }

  private static boolean clean(String text) {
    for (String s : SECRETS) if (text.contains(s)) return false;
    return true;
  }

  public static void main(String[] a) throws Exception {
    Map<Long, String> bots = new HashMap<>();
    bots.put(1L, "Ada");
    Map<Long, String> devices = new HashMap<>();
    devices.put(2L, "My PC");
    int shown = 0;
    for (Jobs.State state : Jobs.State.values()) {
      for (String backend : new String[] {"DCA", "PC", ""}) {
        for (String source : new String[] {"backend", "local"}) {
          Jobs.Job j = job(state, backend, source, "run-9");
          String all = TeamJobs.backendName(j) + "\n" + TeamJobs.evidence(j) + "\n" + TeamJobs.line(j, bots) + "\n"
              + TeamJobs.binding(j, bots, devices) + "\n" + TeamJobs.approval(j);
          T.check(state + "/" + backend + "/" + source + ": no argument, result, error or id text is shown", clean(all));
          shown++;
        }
      }
    }
    T.eq("every state, backend and source was checked", Jobs.State.values().length * 3 * 2, shown);

    // The one thing that is shown on purpose is the run id, once the backend gave one.
    T.check("the run id is shown", TeamJobs.binding(job(Jobs.State.RUNNING, "PC", "backend", "run-9"), bots, devices).contains("run-9"));

    // The Stop summary counts jobs and never names them or their payload.
    List<Jobs.Job> jobs = new ArrayList<>();
    jobs.add(job(Jobs.State.RUNNING, "PC", "backend", "run-1"));
    jobs.add(job(Jobs.State.AWAITING_APPROVAL, "DCA", "backend", "run-2"));
    jobs.add(job(Jobs.State.UNKNOWN, "DCA", "local", ""));
    TeamJobs.StopPlan plan = TeamJobs.stopPlan(jobs);
    T.eq("the plan covers all three jobs", 3, plan.askPc.size() + plan.cancelHere.size() + plan.cannot.size());
    T.check("the Stop summary carries no payload and no title", clean(plan.summary()) && !plan.summary().contains("Safe title"));
    T.done();
  }
}
