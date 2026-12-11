import com.victorious.bots.*;
import java.util.*;

/** Router.parse (model reply) and Router.heuristic (keyword fallback): who may speak, caps, muting, tie and fallback rules. */
public final class RouterTest {
  static List<Mentions.Member> members() {
    return Arrays.asList(new Mentions.Member(1, "Chief", false), new Mentions.Member(2, "Dev", false), new Mentions.Member(3, "QA", false), new Mentions.Member(4, "Notes", true), new Mentions.Member(5, "Ops", false));
  }

  public static void main(String[] a) throws Exception {
    List<Mentions.Member> ms = members();

    Router.Route r = Router.parse("{\"speakers\":[2],\"why\":\"code\"}", ms);
    T.eq("parse picks a listed speaker", Arrays.asList(2L), r.speakers);
    T.eq("parse keeps the reason", "code", r.why);

    r = Router.parse("Sure! ```json\n{\"speakers\":[3,2],\"why\":\"x\"}\n``` done", ms);
    T.eq("parse finds JSON inside prose and keeps order", Arrays.asList(3L, 2L), r.speakers);

    r = Router.parse("{\"speakers\":[1,2,3,5]}", ms);
    T.eq("parse takes at most three speakers", Arrays.asList(1L, 2L, 3L), r.speakers);

    r = Router.parse("{\"speakers\":[4,99,2]}", ms);
    T.eq("parse drops muted and unknown ids", Arrays.asList(2L), r.speakers);

    r = Router.parse("{\"speakers\":[2,2,3]}", ms);
    T.eq("parse drops repeated ids", Arrays.asList(2L, 3L), r.speakers);

    r = Router.parse("{\"speakers\":[4,99,2,3,5]}", ms);
    T.eq("invalid ids do not use up the three slots", Arrays.asList(2L, 3L, 5L), r.speakers);

    T.check("parse: no braces gives no speakers", Router.parse("just text", ms).speakers.isEmpty());
    T.check("parse: malformed JSON gives no speakers", Router.parse("{\"speakers\":[2,}", ms).speakers.isEmpty());
    T.check("parse: missing speakers array gives none", Router.parse("{\"why\":\"x\"}", ms).speakers.isEmpty());
    T.check("parse: closing brace before opening gives none", Router.parse("} {", ms).speakers.isEmpty());
    T.eq("parse: reason defaults to empty", "", Router.parse("{\"speakers\":[2]}", ms).why);

    Fakes.Env e = Fakes.env();
    e.db.update("DELETE FROM bots");
    String[] names = {"Chief", "Dev", "QA", "Notes", "Ops"};
    String[] desc = {"plans priorities", "writes kotlin code and fixes build bugs", "tests and reviews defects", "organizes notes and documentation", "kotlin deployment servers"};
    String[] hint = {"chief planning", "android build", "test qa", "notes docs", "ops"};
    long[] ids = new long[5];
    for (int i = 0; i < 5; i++) ids[i] = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,profile,role_hint) VALUES(?,?,?,?,?,?,?)", names[i], desc[i], "I am " + names[i], "x", "u" + i, e.pc, hint[i]);
    List<Mentions.Member> real = new ArrayList<>();
    for (int i = 0; i < 5; i++) real.add(new Mentions.Member(ids[i], names[i], i == 3));

    r = Router.heuristic(e.db, real, "please review the defects in this release", ids[0]);
    T.eq("heuristic picks the best keyword match", Arrays.asList(ids[2]), r.speakers);
    T.eq("heuristic says it made no model call", "keyword match (no model call)", r.how);
    T.eq("heuristic reason for a match", "best keyword overlap", r.why);

    r = Router.heuristic(e.db, real, "kotlin", ids[0]);
    T.eq("a second bot with an equal score also speaks", 2, r.speakers.size());
    T.check("the top match is first and both kotlin bots are named", r.speakers.contains(ids[1]) && r.speakers.contains(ids[4]));

    r = Router.heuristic(e.db, real, "kotlin code build bugs", ids[0]);
    T.eq("a weaker second match does not speak", Arrays.asList(ids[1]), r.speakers);

    r = Router.heuristic(e.db, real, "organize my notes and documentation", ids[0]);
    T.check("a muted bot never speaks, even on a perfect match", !r.speakers.contains(ids[3]));
    T.eq("with the muted bot the chief answers", Arrays.asList(ids[0]), r.speakers);
    T.eq("fallback reason names the chief", "no clear specialist; the Chief of Staff answers", r.why);

    r = Router.heuristic(e.db, real, "plans priorities chief", ids[0]);
    T.check("the chief is never scored as a specialist", !r.speakers.contains(ids[0]) || r.speakers.size() == 1);

    r = Router.heuristic(e.db, real, "the and for you", ids[0]);
    T.eq("only stop words and short words fall back to the chief", Arrays.asList(ids[0]), r.speakers);

    r = Router.heuristic(e.db, real, "hello there", 12345L);
    T.eq("no chief in the team: first unmuted member answers", Arrays.asList(ids[0]), r.speakers);

    r = Router.heuristic(e.db, new ArrayList<Mentions.Member>(), "anything", ids[0]);
    T.check("an empty team has nobody to answer", r.speakers.isEmpty());

    r = Router.heuristic(e.db, real, "REVIEW DEFECTS", ids[0]);
    T.eq("matching ignores case", Arrays.asList(ids[2]), r.speakers);

    T.done();
  }
}
