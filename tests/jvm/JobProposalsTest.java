import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Victorious Framework — job proposals suggested by a bot.
 *
 * Guards: parsing only ever yields a proposal for the owner to review (it can create nothing by itself), only the
 * two known backends and a plain tool id are accepted, hostile or malformed blocks are skipped without blocking later
 * valid ones, and at most three proposals come out of one reply.
 */
public final class JobProposalsTest {
  static String block(String json) { return "```victorbots-job " + json + "```"; }

  static List<JobProposals.Proposal> parse(String s) { return JobProposals.parse(s); }

  public static void main(String[] a) throws Exception {
    // 1. A valid proposal, with and without optional parts.
    List<JobProposals.Proposal> p = parse("Sure:\n" + block("{\"backend\":\"PC\",\"workspace\":\"main\",\"tool\":\"cmd.unit-tests\",\"title\":\"Run tests\"}"));
    T.eq("one valid proposal", 1, p.size());
    T.eq("backend", "PC", p.get(0).backend);
    T.eq("workspace", "main", p.get(0).workspace);
    T.eq("tool", "cmd.unit-tests", p.get(0).tool);
    T.eq("title", "Run tests", p.get(0).title);
    T.eq("no args means empty args", 0, p.get(0).args.length());
    p = parse(block("{\"backend\":\"DCA\",\"tool\":\"device.apps.list\"}"));
    T.eq("DCA backend accepted", 1, p.size());
    T.eq("title defaults to the tool id", "device.apps.list", p.get(0).title);
    p = parse(block("{\"backend\":\"PC\",\"workspace\":\"w\",\"tool\":\"t\",\"args\":{\"n\":1,\"deep\":{\"x\":[1,2]}}}"));
    T.eq("nested args block still parses", 1, p.size());
    T.eq("args kept", 1, p.get(0).args.optInt("n"));
    T.check("nested args object kept", p.get(0).args.optJSONObject("deep") != null);
    p = parse(block("{\"backend\":\"PC\",\"workspace\":\"w\",\"tool\":\"t\",\"args\":\"rm -rf /\"}"));
    T.eq("a non-object args value is dropped, not kept as text", 1, p.size());
    T.eq("dropped args are empty", 0, p.get(0).args.length());

    // 2. Nothing to propose.
    T.eq("plain text", 0, parse("Please run the tests.").size());
    T.eq("empty reply", 0, parse("").size());
    T.eq("other fenced block is ignored", 0, parse("```json\n{\"backend\":\"PC\",\"tool\":\"t\"}\n```").size());
    T.eq("unclosed block is ignored", 0, parse("```victorbots-job {\"backend\":\"PC\",\"tool\":\"t\"}").size());
    T.eq("inline JSON without the fence is ignored", 0, parse("{\"backend\":\"PC\",\"tool\":\"t\"}").size());

    // 3. Refused values.
    T.eq("unknown backend", 0, parse(block("{\"backend\":\"SHELL\",\"tool\":\"t\"}")).size());
    T.eq("backend is case sensitive", 0, parse(block("{\"backend\":\"pc\",\"tool\":\"t\"}")).size());
    T.eq("missing backend", 0, parse(block("{\"tool\":\"t\"}")).size());
    T.eq("missing tool", 0, parse(block("{\"backend\":\"PC\"}")).size());
    T.eq("tool with a space", 0, parse(block("{\"backend\":\"PC\",\"tool\":\"a b\"}")).size());
    T.eq("tool with a shell separator", 0, parse(block("{\"backend\":\"PC\",\"tool\":\"a;rm\"}")).size());
    T.eq("tool with a path", 0, parse(block("{\"backend\":\"PC\",\"tool\":\"../x\"}")).size());
    T.eq("tool with a newline", 0, parse(block("{\"backend\":\"PC\",\"tool\":\"a\\nb\"}")).size());
    T.eq("tool of 60 characters", 1, parse(block("{\"backend\":\"PC\",\"tool\":\"" + rep('a', 60) + "\"}")).size());
    T.eq("tool of 61 characters", 0, parse(block("{\"backend\":\"PC\",\"tool\":\"" + rep('a', 61) + "\"}")).size());
    T.eq("title of 120 characters", 1, parse(block("{\"backend\":\"PC\",\"tool\":\"t\",\"title\":\"" + rep('x', 120) + "\"}")).size());
    T.eq("title of 121 characters", 0, parse(block("{\"backend\":\"PC\",\"tool\":\"t\",\"title\":\"" + rep('x', 121) + "\"}")).size());
    T.eq("workspace of 32 characters", 1, parse(block("{\"backend\":\"PC\",\"tool\":\"t\",\"workspace\":\"" + rep('w', 32) + "\"}")).size());
    T.eq("workspace of 33 characters", 0, parse(block("{\"backend\":\"PC\",\"tool\":\"t\",\"workspace\":\"" + rep('w', 33) + "\"}")).size());

    // 4. Malformed blocks do not stop later valid ones.
    String good = block("{\"backend\":\"PC\",\"workspace\":\"w\",\"tool\":\"ok\"}");
    p = parse(block("{not json}") + "\n" + block("{\"backend\":\"NOPE\",\"tool\":\"x\"}") + "\n" + good);
    T.eq("only the valid block survives", 1, p.size());
    T.eq("and it is the right one", "ok", p.get(0).tool);

    // 5. At most three per reply, taken in order; refused blocks do not use up a slot.
    StringBuilder five = new StringBuilder();
    for (int i = 1; i <= 5; i++) five.append(block("{\"backend\":\"PC\",\"workspace\":\"w\",\"tool\":\"t" + i + "\"}")).append("\n");
    p = parse(five.toString());
    T.eq("capped at three", 3, p.size());
    T.eq("first three in order", "t1,t2,t3", p.get(0).tool + "," + p.get(1).tool + "," + p.get(2).tool);
    p = parse(block("{\"backend\":\"BAD\",\"tool\":\"x\"}") + five);
    T.eq("a refused block does not use a slot", 3, p.size());
    T.eq("still starts at t1", "t1", p.get(0).tool);

    // 6. Parsing is pure: the class only builds proposals and never reaches a job, a request or the network.
    String src = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/JobProposals.java")), StandardCharsets.UTF_8);
    for (String bad : new String[] {"Jobs.", "Gateway", "Provider.", "java.net", "DcaExec", "Runner", "Db.", "android."})
      T.check("JobProposals does not reference " + bad, !src.contains(bad));

    T.done();
  }

  static String rep(char c, int n) {
    char[] x = new char[n];
    Arrays.fill(x, c);
    return new String(x);
  }
}
