import com.victorious.bots.*;
import com.victorious.bots.Policy.Mode;
import java.util.*;
import org.json.JSONObject;

/**
 * Router.route (the live model call used in Chief of Staff mode): it goes through Gateway with purpose ROUTING, never
 * falls back to cloud, and any refusal, provider error or unusable reply degrades to the keyword heuristic with an
 * honest "how" line. Complements RouterTest (parse and heuristic only).
 */
public final class RouterRouteTest {
  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    e.db.update("DELETE FROM bots");
    String[] names = {"Chief", "Dev", "QA", "Notes"};
    String[] desc = {"plans priorities", "writes kotlin code", "tests and reviews defects", "organizes notes"};
    long[] ids = new long[4];
    for (int i = 0; i < 4; i++) ids[i] = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid,profile) VALUES(?,?,?,?,?,?)", names[i], desc[i], "I am " + names[i], "x", "u" + i, e.pc);
    List<Mentions.Member> ms = new ArrayList<>();
    for (int i = 0; i < 4; i++) ms.add(new Mentions.Member(ids[i], names[i], i == 3)); // Notes is muted

    // 1. A usable model reply is used, goes to the PC, and the roster leaves out the muted bot.
    e.kv.put(Profiles.GLOBAL_POLICY, Mode.PC_ONLY.id);
    final List<String> prompts = new ArrayList<>();
    e.transport = (cfg, turns, stream, sink, cancel) -> {
      e.calls.add(cfg.base + "|" + cfg.key + "|" + cfg.model);
      prompts.add(turns.get(0).content);
      Provider.Reply r = new Provider.Reply();
      r.text = "{\"speakers\":[" + ids[2] + "],\"why\":\"review\"}";
      return r;
    };
    Router.Route r = Router.route(e.db, e.gateway, ids[0], ms, "please review the defects");
    T.eq("model reply picks the named speaker", Arrays.asList(ids[2]), r.speakers);
    T.eq("how says a routing model call was made", "routing model call", r.how);
    T.eq("reason comes from the model", "review", r.why);
    T.eq("one request, to the PC with its token", Arrays.asList("https://192.168.1.20:8443/v1|pc-token-5678|pc-model"), e.calls);
    T.check("roster lists unmuted members", prompts.get(0).contains(ids[1] + ": Dev") && prompts.get(0).contains(ids[2] + ": QA"));
    T.check("roster leaves out the muted member", !prompts.get(0).contains("Notes"));
    JSONObject u = e.db.one("SELECT purpose,ok FROM usage ORDER BY id DESC LIMIT 1");
    T.eq("usage row is purpose ROUTING", "ROUTING", u.optString("purpose"));

    // 2. Routing is background work: a cloud profile is refused under PC_PREFERRED and ALLOW_CLOUD is the only mode that sends.
    e.db.update("UPDATE bots SET profile=?", e.cloud);
    e.kv.put(Profiles.GLOBAL_POLICY, Mode.PC_PREFERRED.id);
    e.calls.clear();
    r = Router.route(e.db, e.gateway, ids[0], ms, "please review the defects");
    T.check("cloud is not used for routing under PC_PREFERRED", e.calls.isEmpty());
    T.check("heuristic still answers", r.speakers.equals(Arrays.asList(ids[2])));
    T.check("how names the refusal", r.how.startsWith("keyword match (routing call not used: "));
    T.check("how carries the start of the policy reason (bounded to 80 characters)", r.how.contains("never falls back to cloud"));
    e.kv.put(Profiles.GLOBAL_POLICY, Mode.PC_ONLY.id);
    r = Router.route(e.db, e.gateway, ids[0], ms, "please review the defects");
    T.check("cloud is not used for routing under PC_ONLY", e.calls.isEmpty() && r.how.startsWith("keyword match (routing call not used: "));

    // 3. A provider error falls back to keywords with the category's message redacted and bounded.
    e.db.update("UPDATE bots SET profile=?", e.pc);
    e.transport = (cfg, turns, stream, sink, cancel) -> {
      e.calls.add("x");
      throw new ProviderError(ProviderError.Category.TIMEOUT, 0, "timed out after 60s talking to 192.168.1.20", false);
    };
    e.calls.clear();
    r = Router.route(e.db, e.gateway, ids[0], ms, "please review the defects");
    T.eq("provider error: one attempt, no retry", 1, e.calls.size());
    T.eq("provider error: keyword choice", Arrays.asList(ids[2]), r.speakers);
    T.check("provider error: how explains", r.how.startsWith("keyword match (routing call not used: "));
    T.check("provider error: how is bounded", r.how.length() < 200);

    // 4. An unusable reply (no listed speaker) also falls back, with its own wording.
    for (String bad : new String[] {"I think Dev should answer", "{\"speakers\":[999]}", "{\"speakers\":[" + ids[3] + "]}"}) {
      e.transport = (cfg, turns, stream, sink, cancel) -> {
        Provider.Reply rep = new Provider.Reply();
        rep.text = bad;
        return rep;
      };
      r = Router.route(e.db, e.gateway, ids[0], ms, "please review the defects");
      T.eq("unusable reply (" + bad + ") uses the heuristic", "keyword match (routing reply was unusable)", r.how);
      T.eq("  and still names a speaker", Arrays.asList(ids[2]), r.speakers);
    }

    // 5. A DroidCommand bot cannot route (it needs an on-screen tap), so it falls back without any call.
    e.db.update("UPDATE bots SET profile=?", e.dca);
    e.kv.put(Profiles.GLOBAL_POLICY, Mode.ALLOW_CLOUD.id);
    e.calls.clear();
    r = Router.route(e.db, e.gateway, ids[0], ms, "please review the defects");
    T.check("DroidCommand is never asked to route", e.calls.isEmpty());
    T.check("DroidCommand refusal falls back to keywords", r.how.startsWith("keyword match (routing call not used: ") && !r.speakers.isEmpty());

    T.done();
  }
}
