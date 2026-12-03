import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

public final class AuditLogTest {
  public static void main(String[] a) throws Exception {
    Fakes.MemKV kv = new Fakes.MemKV();
    long[] t = {5000};
    AuditLog log = new AuditLog(kv, () -> ++t[0]);

    // Bounded by entry count: only the newest MAX_ENTRIES stay.
    for (int i = 0; i < AuditLog.MAX_ENTRIES + 50; i++) log.add("device.apps.list", "abcdef0123456789", "non_root", AuditLog.SENT, "awaiting receipt", "n" + i);
    T.eq("entry count is capped", AuditLog.MAX_ENTRIES, log.list().size());
    T.eq("newest first", "n" + (AuditLog.MAX_ENTRIES + 49), log.list().get(0).note);
    T.eq("oldest kept entry", "n50", log.list().get(AuditLog.MAX_ENTRIES - 1).note);
    T.check("stored size within the byte cap", kv.get(AuditLog.KEY, "").getBytes(StandardCharsets.UTF_8).length <= AuditLog.MAX_BYTES);

    // Bounded by bytes: long fields are cut, so even a hostile caller cannot grow the log.
    String huge = String.join("", Collections.nCopies(5000, "x"));
    for (int i = 0; i < 300; i++) log.add(huge, huge, huge, huge, huge, huge);
    T.check("still within the byte cap after oversized fields", kv.get(AuditLog.KEY, "").getBytes(StandardCharsets.UTF_8).length <= AuditLog.MAX_BYTES);
    AuditLog.Entry big = log.list().get(0);
    T.check("capability cut and sanitised", big.capability.length() <= 60);
    T.check("note cut", big.note.length() <= 121);
    T.check("outcome cut", big.outcome.length() <= 61);
    T.eq("invalid args hash dropped", "", big.argsHash);
    T.eq("invalid tier becomes unknown", "unknown", big.tier);
    T.eq("invalid decision becomes refused (never a success)", "refused", big.decision);

    // Redaction.
    AuditLog r = new AuditLog(new Fakes.MemKV(), () -> 1L);
    r.add("device.apps.list", "", "non_root", AuditLog.REFUSED, "not sent", "failed with token=abcdef123456 and Authorization: Bearer sk-secretvalue12345");
    String note = r.list().get(0).note;
    T.check("token redacted in note", !note.contains("abcdef123456") && !note.contains("secretvalue"));
    r.add("bad capability with token=abcdef123456", "", "non_root", AuditLog.REFUSED, "api_key=zzzzzzzz9999", "");
    AuditLog.Entry e = r.list().get(0);
    T.eq("a free-text capability id is replaced", "[unrecognised]", e.capability);
    T.check("outcome redacted", !e.outcome.contains("zzzzzzzz9999"));

    // Args: only a hash is kept, and it does not depend on key order.
    JSONObject a1 = new JSONObject().put("package", "com.example.secretapp").put("n", 3);
    JSONObject a2 = new JSONObject().put("n", 3).put("package", "com.example.secretapp");
    T.eq("args hash ignores key order", AuditLog.argsHash(a1), AuditLog.argsHash(a2));
    T.check("args hash differs when args differ", !AuditLog.argsHash(a1).equals(AuditLog.argsHash(new JSONObject().put("package", "other"))));
    T.check("hash is 16 hex chars", AuditLog.argsHash(a1).matches("[0-9a-f]{16}"));
    Fakes.MemKV kv2 = new Fakes.MemKV();
    ActionGate g = new ActionGate(kv2, new AuditLog(kv2, () -> 1L), () -> 1L);
    g.execute(s -> { }, "req-0001-abcd", "device.apps.list", a1, "r");
    T.check("arguments themselves are never stored", !kv2.get(AuditLog.KEY, "").contains("secretapp"));

    // Receipt outcomes.
    AuditLog o = new AuditLog(new Fakes.MemKV(), () -> 1L);
    for (String out : new String[] {"denied", "expired", "failed", "refused", "unknown", "no receipt"}) {
      o.add("device.apps.list", "", "non_root", AuditLog.RECEIPT, out, "");
      T.eq("receipt '" + out + "' is not a success", false, o.list().get(0).isSuccess());
    }
    o.add("device.apps.list", "", "non_root", AuditLog.RECEIPT, "EXECUTED", "");
    T.eq("only 'executed' counts (case-insensitive)", true, o.list().get(0).isSuccess());
    o.add("device.apps.list", "", "non_root", AuditLog.SENT, "executed", "");
    T.eq("a 'sent' entry claiming executed is not a success", false, o.list().get(0).isSuccess());

    // A damaged log is dropped, not trusted; it never crashes.
    Fakes.MemKV bad = new Fakes.MemKV();
    bad.put(AuditLog.KEY, "{not json");
    AuditLog b = new AuditLog(bad, () -> 1L);
    T.eq("damaged log reads as empty", 0, b.list().size());
    b.add("device.apps.list", "", "non_root", AuditLog.SENT, "x", "");
    T.eq("and recovers", 1, b.list().size());

    // No schema change was needed.
    T.eq("schema is v8 (per-bot DroidCommand model only; the audit log needs no table)", 8, Migrations.VERSION);
    T.done();
  }
}
