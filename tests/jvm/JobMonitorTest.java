import com.sun.net.httpserver.HttpExchange;
import com.victorious.bots.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import org.json.JSONObject;

/**
 * JobMonitor failure and reconcile paths against a scripted fake runner over real TLS (RunnerTest covers the
 * happy path against the real Python runner). Checks that an unreachable or garbled runner never moves a job,
 * that a runner without a record never invents one, that a send is made at most once, and that a finished job
 * is not polled again.
 */
public final class JobMonitorTest {
  static final String TOKEN = "tok-jobmonitor-test";

  static String ok(String id, String state, long lastSeq, String eventText) {
    JSONObject job = new JSONObject().put("id", id).put("state", state);
    JSONObject o = new JSONObject().put("job", job).put("last_seq", lastSeq);
    if (eventText != null) o.put("events", new org.json.JSONArray().put(new JSONObject().put("seq", lastSeq).put("ts", 1.0).put("stream", "stdout").put("text", eventText)));
    return o.toString();
  }

  public static void main(String[] args) throws Exception {
    TestServer s = new TestServer(Files.createTempDirectory("jobmon"));
    Fakes.Env e = Fakes.env();
    long pc = e.profiles.save(0, "PC", Policy.Kind.PC, "https://127.0.0.1:" + s.port + "/v1", "m", s.fingerprint, null);
    JobMonitor.Clients clients = id -> new RunnerClient(e.profiles.get(id), TOKEN);
    Jobs jobs = new Jobs(e.db);
    JobMonitor mon = new JobMonitor(e.db, jobs, clients);

    // What the scripted runner does for each call; each handler records the query it saw.
    List<String> queries = new CopyOnWriteArrayList<>();
    int[] posts = {0};
    String[] jobsPostReply = {ok("run-1", "queued", 0, null)};
    int[] jobsPostStatus = {200};
    String[] lookupReply = {"{\"jobs\":[]}"};
    String[] eventsReply = {ok("run-1", "running", 1, "step one")};
    s.on("/runner/v1/jobs", ex -> {
      queries.add(ex.getRequestMethod() + " " + String.valueOf(ex.getRequestURI().getQuery()));
      if (ex.getRequestMethod().equals("POST")) {
        posts[0]++;
        TestServer.reply(ex, jobsPostStatus[0], jobsPostReply[0]);
      } else TestServer.reply(ex, 200, lookupReply[0]);
    });
    s.on("/runner/v1/jobs/run-1/events", ex -> {
      queries.add(ex.getRequestMethod() + " " + String.valueOf(ex.getRequestURI().getQuery()));
      TestServer.reply(ex, 200, eventsReply[0]);
    });

    // --- submit sends once and stores the runner's id
    long a = jobs.create("A", e.bot, 0, 0, "PC", pc, "cmd.ok", new JSONObject(), 0, 0);
    mon.submit(a, "main");
    T.eq("submit sent exactly one request", 1, posts[0]);
    T.eq("runner's queued report is stored", Jobs.State.QUEUED, jobs.get(a).state);
    T.eq("runner's id is stored", "run-1", jobs.get(a).remoteId);
    T.eq("source is the backend", "backend", jobs.get(a).stateSource);
    T.check("the access token went out as the credential", s.seen.get(0).auth != null && s.seen.get(0).auth.contains(TOKEN));
    try { mon.submit(a, "main"); T.check("a second submit is refused", false); } catch (IllegalStateException x) { T.check("a second submit is refused", true); }
    T.eq("the refused second submit sent nothing", 1, posts[0]);

    // --- polling asks only for events after the stored sequence, and applies them
    queries.clear();
    JobMonitor.Report r1 = mon.pollOnce();
    T.eq("one active job polled", 1, r1.polled);
    T.eq("poll applied the runner's report", 1, r1.changed);
    T.eq("job is running", Jobs.State.RUNNING, jobs.get(a).state);
    T.eq("sequence stored", 1L, jobs.get(a).lastSeq);
    T.check("first poll asked for events after 0", queries.contains("GET after=0"));
    queries.clear();
    JobMonitor.Report r2 = mon.pollOnce();
    T.check("next poll asks after the stored sequence, not 0", queries.contains("GET after=1"));
    T.eq("a replayed report changes nothing", 0, r2.changed);
    T.eq("one event stored, no duplicate", 1L, e.db.count("SELECT COUNT(*) n FROM job_events WHERE job=?", a));

    // --- a garbled reply is an unreachable runner: the job stays as it was
    eventsReply[0] = "this is not json";
    JobMonitor.Report r3 = mon.pollOnce();
    T.eq("garbled reply counted as unreachable", 1, r3.unreachable);
    T.eq("garbled reply changed nothing", 0, r3.changed);
    T.eq("job is still running", Jobs.State.RUNNING, jobs.get(a).state);
    T.eq("one note per failure", 1, r3.notes.size());
    T.check("the note names the job", r3.notes.get(0).startsWith("Job " + a + ":"));

    // --- a runner that says the job contradicts itself (exit code) is not trusted
    eventsReply[0] = new JSONObject(ok("run-1", "completed", 2, "done")).put("job", new JSONObject().put("id", "run-1").put("state", "completed").put("exit_code", 3)).toString();
    mon.pollOnce();
    T.eq("completed with a non-zero exit code is a failure", Jobs.State.FAILED, jobs.get(a).state);

    // --- a finished job is not polled again
    queries.clear();
    JobMonitor.Report r4 = mon.pollOnce();
    T.eq("terminal jobs are not followed", 0, r4.polled);
    T.eq("nothing was asked of the runner", 0, queries.size());

    // --- unknown job without a remote id: lookup by request id, never a guess
    long b = jobs.create("B", e.bot, 0, 0, "PC", pc, "cmd.ok", new JSONObject(), 0, 0);
    jobs.markSubmitting(b);
    jobs.markUnknown(b, "timed out after sending");
    queries.clear();
    lookupReply[0] = "{\"jobs\":[]}";
    JobMonitor.Report r5 = mon.pollOnce();
    T.eq("runner has no record: still unknown", Jobs.State.UNKNOWN, jobs.get(b).state);
    T.eq("no record is not a failure of the runner", 0, r5.unreachable);
    T.eq("no record changed nothing", 0, r5.changed);
    T.check("the note says the runner has no record", r5.notes.size() == 1 && r5.notes.get(0).contains("no record"));
    T.check("the lookup used the phone's own request id", queries.stream().anyMatch(q -> q.equals("GET request_id=" + jobs.get(b).requestId)));
    T.eq("a lookup never submits", 1, posts[0]);

    // --- the runner does have it: reconciled from its record, still without resubmitting
    lookupReply[0] = new JSONObject().put("jobs", new org.json.JSONArray().put(new JSONObject().put("id", "run-1").put("state", "running"))).toString();
    eventsReply[0] = ok("run-1", "completed", 5, "finished");
    mon.pollOnce();
    T.eq("unknown job reconciled from the runner's record", Jobs.State.COMPLETED, jobs.get(b).state);
    T.eq("reconcile did not resubmit", 1, posts[0]);

    // --- submit when the runner answers with an error after the body went out: unknown, never back to draft
    long c = jobs.create("C", e.bot, 0, 0, "PC", pc, "cmd.ok", new JSONObject(), 0, 0);
    jobsPostStatus[0] = 500;
    jobsPostReply[0] = "{\"error\":\"boom\"}";
    mon.submit(c, "main");
    T.eq("server error after the send is UNKNOWN", Jobs.State.UNKNOWN, jobs.get(c).state);
    T.eq("it was sent once", 2, posts[0]);
    jobsPostStatus[0] = 200;

    // --- submit with a garbled success reply: the runner may have it, so unknown
    long d = jobs.create("D", e.bot, 0, 0, "PC", pc, "cmd.ok", new JSONObject(), 0, 0);
    jobsPostReply[0] = "<html>oops</html>";
    mon.submit(d, "main");
    T.eq("garbled reply to a send is UNKNOWN", Jobs.State.UNKNOWN, jobs.get(d).state);

    // --- a runner nobody is listening on: nothing was sent, back to a draft; polling leaves jobs alone
    s.stop();
    long f = jobs.create("F", e.bot, 0, 0, "PC", pc, "cmd.ok", new JSONObject(), 0, 0);
    int before = posts[0];
    mon.submit(f, "main");
    T.eq("no connection: back to draft", Jobs.State.DRAFT, jobs.get(f).state);
    T.eq("nothing reached the runner", before, posts[0]);
    Jobs.State cState = jobs.get(c).state, dState = jobs.get(d).state;
    JobMonitor.Report r6 = mon.pollOnce();
    T.eq("both unknown jobs were tried", 2, r6.polled);
    T.eq("both counted unreachable", 2, r6.unreachable);
    T.eq("unreachable runner leaves job C as it was", cState, jobs.get(c).state);
    T.eq("unreachable runner leaves job D as it was", dState, jobs.get(d).state);
    T.eq("a draft is not a job the monitor follows", Jobs.State.DRAFT, jobs.get(f).state);

    T.done();
  }
}
