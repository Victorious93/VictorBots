import com.victorious.bots.*;
import java.util.*;

/** Roadmap Phase 5 hand-off preview: selected turns, task state, model need; blockers; no secrets; nothing sent. */
public final class HandoffPreviewTest {
  private static ChatHistory.Msg m(long id, String role, String status, String kind, String body) {
    return new ChatHistory.Msg(id, role, status, kind, body);
  }

  private static String all(HandoffPreview p) {
    return String.join("\n", p.lines());
  }

  public static void main(String[] a) {
    List<ChatHistory.Msg> sel = new ArrayList<>();
    sel.add(m(1, "user", "done", "text", "list my apps"));
    sel.add(m(2, "assistant", "done", "text", "Here   are\nyour apps"));
    sel.add(m(3, "user", "replaced", "text", "old text"));
    sel.add(m(4, "assistant", "error", "text", "boom"));
    sel.add(m(5, "assistant", "done", "notice", "system notice"));
    sel.add(m(6, "user", "pending", "text", "still sending"));

    HandoffPreview ok = HandoffPreview.of(sel, "Home PC", "Queued", "llama3", true);
    T.eq("two turns carried", 2, ok.turns().size());
    T.eq("whitespace folded", "Bot: Here are your apps", ok.turns().get(1));
    T.check("skipped count shown", all(ok).contains("(4 skipped"));
    T.check("can hand off", ok.canHandOff());
    T.check("excluded line always shown", ok.lines().contains(HandoffPreview.EXCLUDED));
    T.check("says nothing sent", all(ok).contains("Nothing has been sent."));
    T.check("no replaced text", !all(ok).contains("old text"));
    T.check("no failed text", !all(ok).contains("boom"));
    T.check("no notice text", !all(ok).contains("system notice"));

    HandoffPreview noModel = HandoffPreview.of(sel, "Home PC", "Queued", "llama3", false);
    T.check("missing model blocks", !noModel.canHandOff());
    T.check("no silent fallback wording", all(noModel).contains("Nothing will fall back to another model."));
    T.check("model not needed ignores availability", HandoffPreview.of(sel, "Home PC", "Queued", null, false).canHandOff());

    HandoffPreview noWorker = HandoffPreview.of(sel, "  ", "Queued", null, true);
    T.check("no approved worker blocks", !noWorker.canHandOff());
    T.check("no worker reads none", all(noWorker).contains("Worker: none"));
    T.check("empty selection blocks", !HandoffPreview.of(new ArrayList<ChatHistory.Msg>(), "Home PC", null, null, true).canHandOff());
    T.check("null selection blocks", !HandoffPreview.of(null, "Home PC", null, null, true).canHandOff());
    T.check("null task reads unknown", all(HandoffPreview.of(sel, "Home PC", null, null, true)).contains("Task state: unknown"));

    List<ChatHistory.Msg> secret = new ArrayList<>();
    secret.add(m(1, "user", "done", "text", "use key " + "s" + "k-" + "abcdefghijklmnopqrstuvwxyz0123456789ABCD" + " for it"));
    String s = all(HandoffPreview.of(secret, "Home PC", "Draft", null, true));
    T.check("key-like text is hidden", !s.contains("abcdefghijklmnop"));

    StringBuilder big = new StringBuilder();
    for (int i = 0; i < 400; i++) big.append('x');
    List<ChatHistory.Msg> longSel = new ArrayList<>();
    longSel.add(m(1, "user", "done", "text", big.toString()));
    String cut = HandoffPreview.of(longSel, "Home PC", "Draft", null, true).turns().get(0);
    T.check("long turn cut and marked", cut.endsWith(" [cut]") && cut.length() < 300);

    // Expired grant (roadmap Continuity: missing model, expired grant, dropped receipt).
    HandoffPreview expired = HandoffPreview.of(sel, "Home PC", "Queued", null, true, false);
    T.check("expired grant blocks", !expired.canHandOff());
    T.check("expired grant says so, renews nothing", all(expired).contains("expired or was revoked") && all(expired).contains("nothing was renewed"));
    T.check("valid grant overload matches the old one", HandoffPreview.of(sel, "Home PC", "Queued", "llama3", true, true).lines()
        .equals(ok.lines()));
    T.check("no worker: only the worker blocker, not a grant one", HandoffPreview.of(sel, "", "Queued", null, true, false).blockers().size() == 1);
    HandoffPreview both = HandoffPreview.of(sel, "Home PC", "Queued", "llama3", false, false);
    T.eq("missing model and expired grant both listed", 2, both.blockers().size());
    T.check("blocked preview still says nothing sent and source untouched", all(both).contains("Nothing has been sent. Your source chat stays as it is."));
    T.eq("selected messages are not changed", "replaced", sel.get(2).status);

    // Dropped receipt: an earlier send with no confirmed receipt blocks a second hand-off (no duplicate work).
    HandoffPreview unconfirmed = HandoffPreview.of(sel, "Home PC", "Queued", "llama3", true, true, true);
    T.check("unconfirmed earlier send blocks", !unconfirmed.canHandOff());
    T.check("says not repeated and not marked done or failed", all(unconfirmed).contains("was not repeated") && all(unconfirmed).contains("not marked done or failed"));
    T.eq("only that one blocker", 1, unconfirmed.blockers().size());
    T.check("no earlier send: old overloads unchanged", HandoffPreview.of(sel, "Home PC", "Queued", "llama3", true, true, false).lines().equals(ok.lines()));
    T.check("blocked by the receipt, still nothing sent", all(unconfirmed).contains("Nothing has been sent. Your source chat stays as it is."));
    T.eq("all three blockers listed together", 3, HandoffPreview.of(sel, "Home PC", "Queued", "llama3", false, false, true).blockers().size());
    T.eq("selected messages still unchanged", "replaced", sel.get(2).status);

    T.done();
  }
}
