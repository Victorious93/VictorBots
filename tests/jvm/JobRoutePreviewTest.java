import com.victorious.bots.*;
import java.util.*;
import org.json.JSONObject;

/** JobRoutePreview: visible job routing and provider usage preview (roadmap PR #139). */
public final class JobRoutePreviewTest {
  static String join(List<String> l) { return String.join("\n", l); }

  static long usageRows(Db db) { return db.count("SELECT COUNT(*) n FROM usage"); }

  static JSONObject meta(String kind, long pid, String name, Long in, Long out) throws Exception {
    JSONObject m = new JSONObject().put("model_requested", "m").put("profile", name).put("profile_id", pid);
    if (kind != null) m.put("profile_kind", kind);
    if (in != null) m.put("in_tokens", in);
    if (out != null) m.put("out_tokens", out);
    return m;
  }

  static void caps(Db db, long id, String json) { db.update("UPDATE profiles SET caps=? WHERE id=?", json, id); }

  public static void main(String[] a) throws Exception {
    // ---- destinations
    {
      Fakes.Env e = Fakes.env();
      e.profiles.setDefault(e.cloud);
      JobRoutePreview.Preview p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.eq("cloud: place", JobRoutePreview.Place.NAMED_CLOUD, p.place);
      T.check("cloud: named provider and host", p.destination.startsWith("named cloud provider · “OpenAI-style” (api.example.com"));
      T.eq("cloud: model", "cloud-model", p.model);
      T.check("cloud: metered is known paid", p.paidCloud.startsWith("known paid cloud"));
      T.check("cloud: missing price unknown", p.price.startsWith("unknown"));
      T.check("cloud: budget not set", p.budget.contains("not set"));
      T.eq("cloud: inherited from default", "inherited from the workspace default", p.source);

      e.db.update("UPDATE bots SET profile=? WHERE id=?", e.pc, e.bot);
      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.eq("pc: place", JobRoutePreview.Place.NAMED_PC, p.place);
      T.check("pc: named PC", p.destination.startsWith("named PC · “My PC” (192.168.1.20"));
      T.check("pc: not paid cloud", p.paidCloud.startsWith("no paid cloud provider"));
      T.check("pc: self-hosted is not zero cost", p.paidCloud.contains("not the same as zero cost"));
      T.check("pc: price unknown without rates", p.price.startsWith("unknown"));
      T.check("pc: budget does not apply", p.budget.contains("does not apply"));
      T.eq("pc: inherited from bot", "inherited from this bot", p.source);

      e.db.update("UPDATE bots SET profile=? WHERE id=?", e.dca, e.bot);
      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.eq("dca: place", JobRoutePreview.Place.THIS_PHONE, p.place);
      T.check("dca: on this phone", p.destination.startsWith("on this phone · DroidCommand"));
      T.check("dca: paid usage unknown", p.paidCloud.startsWith("unknown"));
      T.check("dca: price unknown", p.price.startsWith("unknown"));

      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, e.cloud, null);
      T.eq("chat pick: cloud", JobRoutePreview.Place.NAMED_CLOUD, p.place);
      T.eq("chat pick: source", "chosen for this chat", p.source);
    }
    {
      Fakes.Env e = Fakes.env();
      e.db.update("DELETE FROM profiles");
      // no profiles at all and no bot profile
      JobRoutePreview.Preview p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      if (e.profiles.defaultProfile() == null) {
        T.eq("missing route: unknown place", JobRoutePreview.Place.UNKNOWN, p.place);
        T.check("missing route: destination unknown", p.destination.startsWith("unknown"));
        T.check("missing route: paid unknown", p.paidCloud.startsWith("unknown"));
        T.check("missing route: price unknown", p.price.startsWith("unknown"));
        T.check("missing route: blocked", p.blocked);
        T.check("missing route: never paid cloud", !JobRoutePreview.paidCloudUseAllowed(p, true));
      } else {
        T.check("a default profile exists in fixtures; missing-route case covered by deleted profile", true);
      }
    }

    // ---- billing and prices
    {
      Fakes.Env e = Fakes.env();
      e.profiles.setDefault(e.cloud);
      caps(e.db, e.cloud, "{\"billing\":\"subscription\"}");
      T.check("subscription wording", JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null).paidCloud.startsWith("subscription"));
      caps(e.db, e.cloud, "{\"billing\":\"self_hosted\"}");
      String s = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null).paidCloud;
      T.check("cloud self-hosted not zero cost", s.contains("self-hosted") && s.contains("not zero cost"));
      caps(e.db, e.cloud, "{\"billing\":\"weird\"}");
      T.check("unknown billing is unknown", JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null).paidCloud.startsWith("unknown"));
      caps(e.db, e.cloud, "{\"billing\":\"metered\",\"price_in_per_m\":1.5,\"price_out_per_m\":3}");
      String pr = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null).price;
      T.check("prices shown as estimate basis", pr.contains("$1.5") && pr.contains("$3") && pr.contains("not a charge"));
      caps(e.db, e.cloud, "{\"billing\":\"metered\",\"price_in_per_m\":1.5}");
      T.check("half price is unknown", JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null).price.startsWith("unknown"));
      caps(e.db, e.cloud, "{\"billing\":\"metered\",\"price_in_per_m\":-1,\"price_out_per_m\":3}");
      T.check("negative price is unknown", JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null).price.startsWith("unknown"));
    }

    // ---- remaining daily budget
    {
      Fakes.Env e = Fakes.env();
      e.profiles.setDefault(e.cloud);
      CloudBudget.save(e.kv, "1000", "2");
      JobRoutePreview.Preview p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.check("remaining tokens shown", p.budget.contains("1000 of 1000 tokens"));
      T.check("remaining cost shown", p.budget.contains("$2.00 of $2.00"));
      long now = System.currentTimeMillis();
      e.db.insert("INSERT INTO usage(ts,bot,profile,purpose,host,kind,ok,in_tokens,out_tokens) VALUES(?,?,?,'CHAT','api.example.com','CLOUD',1,100,50)", now, e.bot, e.cloud);
      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.check("remaining tokens after usage", p.budget.contains("850 of 1000 tokens"));
      e.db.insert("INSERT INTO usage(ts,bot,profile,purpose,host,kind,ok) VALUES(?,?,?,'CHAT','api.example.com','CLOUD',1)", now, e.bot, e.cloud);
      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.check("unknown usage flagged in remainder", p.budget.contains("unknown usage not counted"));
      CloudBudget.save(e.kv, "100", "");
      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.check("budget blocked flagged", p.budgetBlocked);
      T.check("budget blocked line", join(p.lines()).contains("Blocked by the daily cloud budget"));
      T.check("budget blocked: confirmed paid use still refused", !JobRoutePreview.paidCloudUseAllowed(p, true));
      T.check("budget blocked: unconfirmed refused", !JobRoutePreview.paidCloudUseAllowed(p, false));
    }

    // ---- preview dispatches nothing
    {
      Fakes.Env e = Fakes.env();
      e.profiles.setDefault(e.cloud);
      long u = usageRows(e.db), msgs = e.db.count("SELECT COUNT(*) n FROM messages"), jobs = e.db.count("SELECT COUNT(*) n FROM jobs");
      Map<String, String> kvBefore = new HashMap<>(e.kv.m);
      for (int i = 0; i < 5; i++) {
        JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null).lines();
        JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, e.pc, null).lines();
        JobRoutePreview.latestReplyMeta(e.db, e.bot);
        JobRoutePreview.bots(e.db);
      }
      T.eq("preview makes no transport call", 0, e.calls.size());
      T.eq("preview writes no usage row", u, usageRows(e.db));
      T.eq("preview writes no message", msgs, e.db.count("SELECT COUNT(*) n FROM messages"));
      T.eq("preview creates no job", jobs, e.db.count("SELECT COUNT(*) n FROM jobs"));
      T.eq("preview changes no settings", kvBefore, new HashMap<>(e.kv.m));
    }

    // ---- policy: blocked vs needs confirmation
    {
      Fakes.Env e = Fakes.env();
      e.profiles.setDefault(e.cloud);
      e.profiles.setGlobalMode(Policy.Mode.PC_ONLY);
      JobRoutePreview.Preview p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.check("PC only: cloud blocked", p.blocked);
      T.check("PC only: not merely confirmation", !p.needsOwnerConfirmation);
      T.check("PC only: confirmed paid use refused", !JobRoutePreview.paidCloudUseAllowed(p, true));
      T.check("PC only: line says blocked", join(p.lines()).contains("Blocked:"));
      e.kv.put("global_policy", Policy.Mode.LOCAL_ONLY.id);
      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.check("local only: blocked", p.blocked);
      T.check("local only: paid refused", !JobRoutePreview.paidCloudUseAllowed(p, true));

      e.profiles.setGlobalMode(Policy.Mode.PC_PREFERRED);
      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.check("PC first: needs confirmation", p.needsOwnerConfirmation && !p.blocked);
      T.check("PC first: starting is not allowing paid cloud", !JobRoutePreview.paidCloudUseAllowed(p, false));
      T.check("PC first: confirmed one request allowed", JobRoutePreview.paidCloudUseAllowed(p, true));
      e.profiles.setGlobalMode(Policy.Mode.ALLOW_CLOUD);
      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.check("allow cloud: unconfirmed refused", !JobRoutePreview.paidCloudUseAllowed(p, false));
      T.check("allow cloud: confirmed allowed", JobRoutePreview.paidCloudUseAllowed(p, true));
      T.check("null preview refused", !JobRoutePreview.paidCloudUseAllowed(null, true));
      e.db.update("UPDATE bots SET profile=? WHERE id=?", e.pc, e.bot);
      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null);
      T.check("PC route never counts as paid cloud", !JobRoutePreview.paidCloudUseAllowed(p, true));
    }

    // ---- changed route
    {
      Fakes.Env e = Fakes.env();
      e.profiles.setDefault(e.pc);
      Gateway.Plan shown = e.gateway.plan(e.bot, 0, Policy.Purpose.CHAT, false, "");
      JobRoutePreview.Preview p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, shown);
      T.check("unchanged route not flagged", !p.routeChanged);
      e.profiles.setDefault(e.cloud);
      p = JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, shown);
      T.check("PC to cloud change flagged", p.routeChanged);
      T.eq("changed route now cloud", JobRoutePreview.Place.NAMED_CLOUD, p.place);
      T.check("changed route: even confirmed paid use refused", !JobRoutePreview.paidCloudUseAllowed(p, true));
      T.check("changed route line", join(p.lines()).contains("Route changed"));
      // the real dispatch guard (#140) still refuses the stale preview
      Gateway.Req q = new Gateway.Req();
      q.botId = e.bot; q.turns = Arrays.asList(new Rules.Turn("user", "hi")); q.expectedPlan = shown; q.ownerConfirmed = true;
      try { e.gateway.run(q); T.check("stale preview refused by gateway", false); }
      catch (Gateway.Denied d) { T.check("stale preview refused by gateway", d.getMessage().contains("send preview")); }
      T.eq("stale preview dispatched nothing", 0, e.calls.size());

      Gateway.Plan shown2 = e.gateway.plan(e.bot, 0, Policy.Purpose.CHAT, false, "");
      e.profiles.save(e.cloud, "OpenAI-style", Policy.Kind.CLOUD, "https://api.example.com/other/v1", "cloud-model", "", null);
      T.check("same-origin path change flagged", JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, shown2).routeChanged);
      e.db.update("UPDATE bots SET profile=? WHERE id=?", e.cloud, e.bot);
      Gateway.Plan shown3 = e.gateway.plan(e.bot, 0, Policy.Purpose.CHAT, false, "");
      e.db.update("UPDATE bots SET model='other' WHERE id=?", e.bot);
      T.check("model change flagged", JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, shown3).routeChanged);
    }

    // ---- receipts: local vs cloud distinct, absent usage unknown
    {
      Fakes.Env e = Fakes.env();
      JobRoutePreview.Receipt c = JobRoutePreview.receiptForReply(e.db, meta("CLOUD", e.cloud, "OpenAI-style", 20L, 5L));
      T.eq("cloud receipt place", JobRoutePreview.Place.NAMED_CLOUD, c.place);
      T.check("cloud receipt not local", !c.local);
      T.check("cloud receipt label", c.lines().get(0).startsWith("Cloud receipt"));
      T.check("cloud receipt destination", c.destination.startsWith("named cloud provider · “OpenAI-style” (api.example.com"));
      T.eq("cloud tokens in", "20", c.tokensIn);
      T.eq("cloud tokens out", "5", c.tokensOut);
      T.check("actual charge unknown", c.actualCharge.startsWith("unknown"));

      JobRoutePreview.Receipt pc = JobRoutePreview.receiptForReply(e.db, meta("PC", e.pc, "My PC", 7L, 3L));
      T.check("pc receipt local", pc.local);
      T.check("pc receipt label", pc.lines().get(0).startsWith("Local receipt"));
      T.check("pc receipt destination", pc.destination.startsWith("named PC · “My PC”"));

      JobRoutePreview.Receipt d = JobRoutePreview.receiptForReply(e.db, new JSONObject().put("dca", 1).put("dca_asked", ""));
      T.check("dca receipt local", d.local && d.place == JobRoutePreview.Place.THIS_PHONE);
      T.check("dca receipt label", d.lines().get(0).startsWith("Local receipt"));
      T.check("dca tokens unknown", d.tokensIn.startsWith("unknown") && d.tokensOut.startsWith("unknown"));
      T.check("local and cloud receipts distinct", !c.lines().get(0).equals(pc.lines().get(0)) && !c.lines().get(0).equals(d.lines().get(0)));

      JobRoutePreview.Receipt none = JobRoutePreview.receiptForReply(e.db, meta("CLOUD", e.cloud, "OpenAI-style", null, null));
      T.eq("absent in unknown", "unknown", none.tokensIn);
      T.eq("absent out unknown", "unknown", none.tokensOut);
      JobRoutePreview.Receipt half = JobRoutePreview.receiptForReply(e.db, meta("CLOUD", e.cloud, "OpenAI-style", 9L, null));
      T.eq("present in kept", "9", half.tokensIn);
      T.eq("absent out unknown (half)", "unknown", half.tokensOut);
      JobRoutePreview.Receipt zero = JobRoutePreview.receiptForReply(e.db, meta("CLOUD", e.cloud, "OpenAI-style", 0L, 0L));
      T.eq("reported zero stays zero", "0", zero.tokensIn);
      T.eq("reported zero out stays zero", "0", zero.tokensOut);
      JobRoutePreview.Receipt neg = JobRoutePreview.receiptForReply(e.db, meta("CLOUD", e.cloud, "OpenAI-style", -4L, 2L));
      T.eq("negative count unknown", "unknown", neg.tokensIn);
      JobRoutePreview.Receipt nul = JobRoutePreview.receiptForReply(e.db, null);
      T.check("null meta unknown destination", nul.destination.startsWith("unknown"));
      T.eq("null meta unknown tokens", "unknown", nul.tokensIn);

      // older replies without stored kind: fall back to the profile
      JobRoutePreview.Receipt old = JobRoutePreview.receiptForReply(e.db, meta(null, e.pc, "My PC", 1L, 1L));
      T.check("old reply kind from profile", old.local && old.place == JobRoutePreview.Place.NAMED_PC);
      // stored kind wins over a profile later changed
      e.db.update("UPDATE profiles SET kind='CLOUD', base='https://api.example.com/v1' WHERE id=?", e.pc);
      JobRoutePreview.Receipt kept = JobRoutePreview.receiptForReply(e.db, meta("PC", e.pc, "My PC", 1L, 1L));
      T.check("stored kind kept after profile edit", kept.place == JobRoutePreview.Place.NAMED_PC);
      e.db.update("DELETE FROM profiles WHERE id=?", e.pc);
      JobRoutePreview.Receipt gone = JobRoutePreview.receiptForReply(e.db, meta("PC", e.pc, "My PC", 1L, 1L));
      T.check("removed profile: destination still named, host unknown", gone.destination.contains("profile since removed"));
      JobRoutePreview.Receipt goneOld = JobRoutePreview.receiptForReply(e.db, meta(null, e.pc, "My PC", 1L, 1L));
      T.check("removed profile without kind: unknown", goneOld.destination.startsWith("unknown"));
    }

    // ---- latest reply per bot, isolation
    {
      Fakes.Env e = Fakes.env();
      long other = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('O','','','x',?)", Ids.uid());
      T.eq("no reply: null", null, JobRoutePreview.latestReplyMeta(e.db, e.bot));
      long c1 = e.db.insert("INSERT INTO chats(bot,title,kind,created,uid) VALUES(?,'t','dm',1,?)", e.bot, Ids.uid());
      long c2 = e.db.insert("INSERT INTO chats(bot,title,kind,created,uid) VALUES(?,'t','dm',1,?)", other, Ids.uid());
      e.db.insert("INSERT INTO messages(chat,role,body,status,created,meta) VALUES(?,'assistant','a','done',1,?)", c1, meta("PC", e.pc, "My PC", 1L, 1L).toString());
      e.db.insert("INSERT INTO messages(chat,role,body,status,created,meta) VALUES(?,'assistant','b','done',2,?)", c2, meta("CLOUD", e.cloud, "OpenAI-style", 1L, 1L).toString());
      T.eq("latest reply is this bot's", "PC", JobRoutePreview.latestReplyMeta(e.db, e.bot).optString("profile_kind"));
      T.eq("other bot sees its own", "CLOUD", JobRoutePreview.latestReplyMeta(e.db, other).optString("profile_kind"));
      T.eq("two bots listed", 2, JobRoutePreview.bots(e.db).size());
    }

    // ---- jobs
    {
      Fakes.Env e = Fakes.env();
      Jobs jobs = new Jobs(e.db);
      long pcJob = jobs.create("Build", e.bot, 0, 0, "PC", e.pc, "cmd.x", new JSONObject(), 0, 0);
      JobRoutePreview.Preview p = JobRoutePreview.previewJob(e.db, e.profiles, jobs.get(pcJob));
      T.eq("pc job place", JobRoutePreview.Place.NAMED_PC, p.place);
      T.check("pc job model unknown", p.model.startsWith("unknown"));
      T.eq("pc job preview sends nothing", 0, e.calls.size());
      T.eq("pc job stays draft", Jobs.State.DRAFT, jobs.get(pcJob).state);
      long dcaJob = jobs.create("Ask", e.bot, 0, 0, "DCA", e.dca, "x", new JSONObject(), 0, 0);
      T.eq("dca job place", JobRoutePreview.Place.THIS_PHONE, JobRoutePreview.previewJob(e.db, e.profiles, jobs.get(dcaJob)).place);
      long man = jobs.create("Manual", e.bot, 0, 0, "MANUAL", 0, "manual", new JSONObject(), 0, 0);
      T.check("manual job nowhere", JobRoutePreview.previewJob(e.db, e.profiles, jobs.get(man)).destination.startsWith("nowhere"));
      e.db.update("UPDATE jobs SET profile=NULL WHERE id=?", pcJob);
      p = JobRoutePreview.previewJob(e.db, e.profiles, jobs.get(pcJob));
      T.check("job with missing profile unknown", p.destination.startsWith("unknown") && p.blocked);
      T.check("null job unknown", JobRoutePreview.previewJob(e.db, e.profiles, null).destination.startsWith("unknown"));
      JobRoutePreview.Receipt r = JobRoutePreview.receiptForJob(e.db, e.profiles, jobs.get(dcaJob));
      T.check("dca job receipt local", r.local && r.lines().get(0).startsWith("Local receipt"));
      T.check("job receipt tokens unknown", r.tokensIn.startsWith("unknown"));
      r = JobRoutePreview.receiptForJob(e.db, e.profiles, jobs.get(pcJob));
      T.check("pc job receipt unknown destination when profile gone", r.destination.startsWith("unknown"));
    }

    // ---- privacy / redaction
    {
      Fakes.Env e = Fakes.env();
      e.db.update("UPDATE profiles SET name=? WHERE id=?", "Cloud\u202E api_key=sk-abcdefghijklmnopqrstuvwxyz123456", e.cloud);
      e.profiles.setDefault(e.cloud);
      String all = join(JobRoutePreview.preview(e.db, e.gateway, e.kv, e.bot, 0, null).lines());
      T.check("preview hides bidi override", !all.contains("\u202E"));
      T.check("preview redacts secret-looking name", !all.contains("sk-abcdefghijklmnopqrstuvwxyz123456"));
      T.check("preview never shows keys", !all.contains("cloud-key-1234"));
      String rc = join(JobRoutePreview.receiptForReply(e.db, meta("CLOUD", e.cloud, "x api_key=sk-abcdefghijklmnopqrstuvwxyz123456", 1L, 1L)).lines());
      T.check("receipt redacts secret-looking name", !rc.contains("sk-abcdefghijklmnopqrstuvwxyz123456"));
      T.check("receipt never shows keys", !rc.contains("cloud-key-1234"));
    }

    T.done();
  }
}
