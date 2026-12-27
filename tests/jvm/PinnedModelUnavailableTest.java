import com.victorious.bots.*;
import com.victorious.bots.Policy.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Roadmap "DroidCommand action results for teams" / "Victorious Continuity": a bot pinned to a model that the provider
 * does not know must fail as MODEL_UNAVAILABLE. Behaviour pin only; no production change. A fake peer answers "unknown
 * model" and the test checks that exactly one request was made for exactly the pinned model, no other model or profile
 * was tried (no silent swap, no PC or cloud fallback for background work), the bot's pin is untouched, and the usage
 * ledger records the failure without any message text.
 */
public final class PinnedModelUnavailableTest {
  private static final String PIN = "pinned-model-x";

  private static Gateway.Req req(Fakes.Env e, Purpose p) {
    Gateway.Req r = new Gateway.Req();
    r.purpose = p;
    r.botId = e.bot;
    r.turns = Arrays.asList(new Rules.Turn("system", "s"), new Rules.Turn("user", "private text 4417"));
    r.ownerConfirmed = p.ownerInitiated;
    return r;
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    e.profiles.setDefault(e.cloud);
    e.kv.put(Profiles.GLOBAL_POLICY, Mode.ALLOW_CLOUD.id);
    e.db.exec("UPDATE bots SET profile=" + e.cloud + ", model='" + PIN + "' WHERE id=" + e.bot);
    e.transport = (cfg, turns, stream, sink, cancel) -> {
      e.calls.add(cfg.base + "|" + cfg.key + "|" + cfg.model);
      throw new ProviderError(ProviderError.Category.MODEL_UNAVAILABLE, 404, "The server does not know this model.", false);
    };

    for (Purpose p : new Purpose[] {Purpose.CHAT, Purpose.ROUTINE, Purpose.TEAM}) {
      e.calls.clear();
      ProviderError got = null;
      try {
        e.gateway.run(req(e, p));
      } catch (ProviderError pe) {
        got = pe;
      }
      T.check(p + ": fails with a provider error", got != null);
      if (got != null) T.eq(p + ": category is MODEL_UNAVAILABLE", ProviderError.Category.MODEL_UNAVAILABLE, got.category);
      T.eq(p + ": exactly one request, no retry or second route", 1, e.calls.size());
      T.check(p + ": it asked for the pinned model on the bot's cloud profile",
          e.calls.size() == 1 && e.calls.get(0).endsWith("|" + PIN) && e.calls.get(0).startsWith("https://api.example.com"));
      T.check(p + ": the PC profile was not tried", e.calls.stream().noneMatch(c -> c.contains("192.168.1.20")));
    }

    T.eq("the bot keeps its pinned model", PIN, e.db.one("SELECT model FROM bots WHERE id=?", e.bot).optString("model"));
    T.eq("the bot keeps its profile", e.cloud, e.db.one("SELECT profile FROM bots WHERE id=?", e.bot).optLong("profile"));

    List<JSONObject> rows = e.db.rows("SELECT purpose,requested_model,ok,error,in_tokens FROM usage ORDER BY id");
    T.eq("one ledger row per failed request", 3, rows.size());
    for (JSONObject r : rows) {
      T.eq("ledger: failed", 0, r.optInt("ok"));
      T.eq("ledger: category recorded", "MODEL_UNAVAILABLE", r.optString("error"));
      T.eq("ledger: requested model recorded", PIN, r.optString("requested_model"));
      T.check("ledger: no message text", !r.toString().contains("4417"));
    }

    // A later explicit request is a new, single request; nothing is queued or replayed in between.
    e.calls.clear();
    try {
      e.gateway.run(req(e, Purpose.CHAT));
    } catch (ProviderError expected) {
      // fine
    }
    T.eq("a new owner request makes one new request", 1, e.calls.size());
    T.done();
  }
}
