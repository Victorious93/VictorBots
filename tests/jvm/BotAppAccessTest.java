import com.victorious.bots.*;
import java.util.*;
import org.json.*;

/**
 * Per-bot app and task access: deny by default, app switch gates its tasks, bot isolation,
 * global tier overrides bot switches, discover/import never enable, future dotted apps group
 * independently, bot deletion cleanup, and ActionGate refusal messages.
 */
public final class BotAppAccessTest {
  static long now = 3_000_000L;

  static final class Rec implements ActionGate.Sender {
    final List<String> sent = new ArrayList<>();
    public void deliver(String json) { sent.add(json); }
  }

  static void allowAll(KV kv, long bot, String app, List<String> caps) {
    BotAppAccess.setAppAllowed(kv, bot, app, true);
    for (String c : caps) BotAppAccess.setTaskAllowed(kv, bot, c, true);
  }

  static String discover(String... caps) {
    StringBuilder b = new StringBuilder("{\"v\":1,\"ok\":true,\"capabilities\":[");
    for (int i = 0; i < caps.length; i++) b.append(i > 0 ? "," : "").append("{\"id\":\"").append(caps[i]).append("\"}");
    return b.append("]}").toString();
  }

  static Set<String> appIds(KV kv) {
    Set<String> s = new TreeSet<>();
    for (BotAppAccess.App a : BotAppAccess.appsFor(kv)) s.add(a.id);
    return s;
  }

  static List<String> capsOf(KV kv, String app) {
    for (BotAppAccess.App a : BotAppAccess.appsFor(kv)) if (a.id.equals(app)) return a.capabilities;
    return Collections.emptyList();
  }


  static String repeat(String s, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(s);
    return b.toString();
  }

  interface Thrower { void run() throws Exception; }

  static boolean throwsIae(Thrower t) {
    try { t.run(); return false; } catch (IllegalArgumentException e) { return true; } catch (Exception e) { return false; }
  }

  public static void main(String[] a) throws Exception {
    Fakes.Env e = Fakes.env();
    Fakes.MemKV kv = new Fakes.MemKV();
    AuditLog audit = new AuditLog(kv, () -> now);
    ActionGate gate = new ActionGate(kv, audit, () -> now).withDb(e.db);
    Rec rec = new Rec();
    long botA = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('Texter','','','✦',?)", Ids.uid());
    long botB = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('Reader','','','✦',?)", Ids.uid());

    // 1. Default OFF for apps and tasks, for every bot and every browser task.
    for (long b : new long[] {botA, botB}) {
      T.eq("browser app off by default for bot " + b, false, BotAppAccess.isAppAllowed(kv, b, "browser"));
      for (String c : BrowserExec.ALL) {
        T.eq(c + " off by default for bot " + b, false, BotAppAccess.isTaskAllowed(kv, b, "browser", c));
        T.eq(c + " switch off by default for bot " + b, false, BotAppAccess.taskSwitchOn(kv, b, c));
      }
    }
    T.eq("bot id 0 is never allowed an app", false, BotAppAccess.isAppAllowed(kv, 0, "browser"));
    T.eq("negative bot id is never allowed a task", false, BotAppAccess.isTaskAllowed(kv, -1, "browser", BrowserExec.TAB_LIST));

    // 2. Grouping.
    T.eq("browser.page.read -> browser", "browser", BotAppAccess.appIdFor("browser.page.read"));
    T.eq("victorsms.sms.send -> victorsms", "victorsms", BotAppAccess.appIdFor("victorsms.sms.send"));
    T.eq("sms.send -> sms", "sms", BotAppAccess.appIdFor("sms.send"));
    T.eq("email.read -> email", "email", BotAppAccess.appIdFor("email.read"));
    T.eq("undotted id has no app", "", BotAppAccess.appIdFor("nodots"));
    T.eq("device.apps.list is not a per-bot app", false, BotAppAccess.isAppCapability("device.apps.list"));
    T.eq("shizuku.* is not a per-bot app", false, BotAppAccess.isAppCapability("shizuku.package.grant"));
    T.eq("root.* is not a per-bot app", false, BotAppAccess.isAppCapability("root.file.read"));
    T.eq("uppercase ids are rejected", false, BotAppAccess.isAppCapability("Browser.Tab.List"));
    T.eq("browser label", "Victorious Browser", BotAppAccess.appLabel("browser"));
    T.eq("victorsms label", "VictorSMS", BotAppAccess.appLabel("victorsms"));
    T.eq("unknown app label is capitalised", "Foo", BotAppAccess.appLabel("foo"));
    T.eq("only Victorious Browser is listed before any discover", Collections.singleton("browser"), appIds(kv));
    T.eq("browser lists its 8 tasks", 8, capsOf(kv, "browser").size());
    List<String> bc = capsOf(kv, "browser");
    T.eq("read/navigate tasks come first", BrowserExec.READ_AND_NAVIGATE, bc.subList(0, 5));
    T.eq("interactive tasks come last", BrowserExec.MUTATIONS, bc.subList(5, 8));

    // 3. Global browser tier OFF overrides bot switches ON.
    allowAll(kv, botA, "browser", BrowserExec.ALL);
    T.eq("bot A app on", true, BotAppAccess.isAppAllowed(kv, botA, "browser"));
    T.eq("bot A task on", true, BotAppAccess.isTaskAllowed(kv, botA, "browser", BrowserExec.TAB_LIST));
    ActionGate.Result r = gate.execute(rec, "req-glob-0001", BrowserExec.TAB_LIST, new JSONObject(), "t", botA);
    T.eq("global tier off refuses even with bot switches on", ActionGate.Verdict.REFUSED, r.verdict);
    T.check("  global reason is kept", r.reason.contains("Capability tiers"));
    T.eq("  nothing sent", 0, rec.sent.size());
    Policy.setTierSwitch(kv, Policy.Tier.BROWSER, true);

    // 4. Strict bot isolation: A enabled does not enable B.
    r = gate.execute(rec, "req-bota-0001", BrowserExec.TAB_LIST, new JSONObject().put("limit", 5), "t", botA);
    T.eq("bot A with app+task on is sent", ActionGate.Verdict.SENT, r.verdict);
    T.eq("  one request", 1, rec.sent.size());
    r = gate.execute(rec, "req-botb-0001", BrowserExec.TAB_LIST, new JSONObject(), "t", botB);
    T.eq("bot B stays refused", ActionGate.Verdict.REFUSED, r.verdict);
    T.eq("  nothing more sent", 1, rec.sent.size());
    T.check("  refusal names bot B", r.reason.contains("bot “Reader”"));
    T.check("  refusal names the app", r.reason.contains("Victorious Browser"));
    T.check("  refusal names the task", r.reason.contains("browser.tab.list"));
    T.check("  refusal says where to turn it on", r.reason.contains("App & task access"));
    T.check("  refusal says nothing was sent", r.reason.contains("Nothing was sent."));
    T.eq("  refusal audited", AuditLog.REFUSED, audit.list().get(0).decision);
    T.eq("preview for bot B is refused too", ActionGate.Verdict.REFUSED, gate.preview(BrowserExec.TAB_LIST, botB).verdict);
    T.eq("request not tied to a bot is unaffected", ActionGate.Verdict.SENT, gate.preview(BrowserExec.TAB_LIST, 0).verdict);
    T.eq("legacy preview without bot is unaffected", ActionGate.Verdict.SENT, gate.preview(BrowserExec.TAB_LIST).verdict);

    // 5. App ON + one task OFF blocks only that task.
    BotAppAccess.setTaskAllowed(kv, botA, BrowserExec.PAGE_CLICK, false);
    r = gate.execute(rec, "req-bota-0002", BrowserExec.PAGE_CLICK, new JSONObject().put("ref", "el-1"), "t", botA);
    T.eq("bot A click refused when its task is off", ActionGate.Verdict.REFUSED, r.verdict);
    T.check("  task-off reason says the app is allowed but the task is off", r.reason.contains("but the task “browser.page.click” is off"));
    T.check("  task-off reason names the bot", r.reason.contains("bot “Texter”"));
    T.eq("bot A read still allowed", ActionGate.Verdict.SENT, gate.preview(BrowserExec.PAGE_READ, botA).verdict);
    BotAppAccess.setTaskAllowed(kv, botA, BrowserExec.PAGE_CLICK, true);

    // 6. App OFF blocks all tasks even if task bits were set.
    BotAppAccess.setAppAllowed(kv, botA, "browser", false);
    for (String c : BrowserExec.ALL) {
      T.eq("task bit stays stored for " + c, true, BotAppAccess.taskSwitchOn(kv, botA, c));
      T.eq("app off blocks " + c, false, BotAppAccess.isTaskAllowed(kv, botA, "browser", c));
      T.eq("gate refuses " + c + " with app off", ActionGate.Verdict.REFUSED, gate.preview(c, botA).verdict);
    }
    T.check("app-off reason says the bot is not allowed to use the app", gate.preview(BrowserExec.TAB_LIST, botA).reason.contains("is not allowed to use Victorious Browser"));
    BotAppAccess.setAppAllowed(kv, botA, "browser", true);
    T.eq("turning the app back on restores the stored task bits", true, BotAppAccess.isTaskAllowed(kv, botA, "browser", BrowserExec.TAB_LIST));
    T.eq("task in the wrong app is refused", false, BotAppAccess.isTaskAllowed(kv, botA, "victorsms", BrowserExec.TAB_LIST));

    // 7. requires_confirm retry path is gated the same way.
    BotAppAccess.setTaskAllowed(kv, botA, BrowserExec.PAGE_SUBMIT, false);
    int before = rec.sent.size();
    r = gate.execute(rec, "req-retry-001", BrowserExec.PAGE_SUBMIT, new JSONObject().put("ref", "el-2").put("confirmId", "c-123"), "retry", botA);
    T.eq("confirm retry with task off is refused", ActionGate.Verdict.REFUSED, r.verdict);
    T.eq("  nothing sent", before, rec.sent.size());
    BotAppAccess.setTaskAllowed(kv, botA, BrowserExec.PAGE_SUBMIT, true);

    // 8. Non-privileged DroidCommand catalogue is not per-bot gated.
    T.eq("device.apps.list for a bot with nothing on is sent as before", ActionGate.Verdict.SENT, gate.preview("device.apps.list", botB).verdict);
    // Privileged capabilities stay refused/unavailable regardless of bot switches.
    T.eq("unknown capability for a bot stays refused", ActionGate.Verdict.REFUSED, gate.preview("something.new", botA).verdict);

    // 9. Discover never auto-enables; future apps appear grouped, OFF.
    Fakes.MemKV kv2 = new Fakes.MemKV();
    ActionGate gate2 = new ActionGate(kv2, new AuditLog(kv2, () -> now), () -> now).withDb(e.db);
    gate2.recordDiscover(DcaExecCodec.parse(discover("browser.tab.list", "browser.page.read", "victorsms.sms.send", "victorsms.sms.read",
        "victorsms.email.read", "victorsms.email.send", "device.apps.list", "shizuku.package.grant", "Bad.Cap", "nodots")));
    T.eq("discover lists victorsms", true, appIds(kv2).contains("victorsms"));
    T.eq("discover does not list device/shizuku as apps", new TreeSet<>(Arrays.asList("browser", "victorsms")), appIds(kv2));
    T.eq("victorsms has 4 tasks", 4, capsOf(kv2, "victorsms").size());
    T.eq("browser tier still off after discover", false, Policy.tierSwitchOn(kv2, Policy.Tier.BROWSER));
    for (long b : new long[] {botA, botB}) {
      T.eq("discover did not enable browser app for bot " + b, false, BotAppAccess.isAppAllowed(kv2, b, "browser"));
      T.eq("discover did not enable victorsms app for bot " + b, false, BotAppAccess.isAppAllowed(kv2, b, "victorsms"));
      for (String c : capsOf(kv2, "victorsms")) T.eq("discover did not enable " + c + " for bot " + b, false, BotAppAccess.isTaskAllowed(kv2, b, "victorsms", c));
      for (String c : BrowserExec.ALL) T.eq("discover did not enable " + c + " for bot " + b, false, BotAppAccess.isTaskAllowed(kv2, b, "browser", c));
    }
    gate2.recordDiscover(DcaExecCodec.parse("{\"v\":1,\"ok\":false,\"error\":\"nope\",\"capabilities\":[{\"id\":\"evil.app.run\"}]}"));
    T.eq("failed discover reply adds nothing", false, appIds(kv2).contains("evil"));
    gate2.recordDiscover(null);
    T.eq("missing reply keeps listing", true, appIds(kv2).contains("victorsms"));

    // 10. Future app tasks gate independently per bot.
    BotAppAccess.setAppAllowed(kv2, botA, "victorsms", true);
    BotAppAccess.setTaskAllowed(kv2, botA, "victorsms.sms.send", true);
    T.eq("bot A sms.send allowed", true, BotAppAccess.isTaskAllowed(kv2, botA, "victorsms", "victorsms.sms.send"));
    T.eq("bot A email.read still off", false, BotAppAccess.isTaskAllowed(kv2, botA, "victorsms", "victorsms.email.read"));
    T.eq("bot A sms.read still off", false, BotAppAccess.isTaskAllowed(kv2, botA, "victorsms", "victorsms.sms.read"));
    T.eq("bot B victorsms still off", false, BotAppAccess.isTaskAllowed(kv2, botB, "victorsms", "victorsms.sms.send"));
    T.eq("bot A browser unaffected by victorsms switch", false, BotAppAccess.isAppAllowed(kv2, botA, "browser"));
    String d = BotAppAccess.denial(e.db, kv2, botA, "victorsms.email.read");
    T.check("future task denial names VictorSMS and the task", d != null && d.contains("VictorSMS") && d.contains("victorsms.email.read"));
    T.eq("allowed future task has no denial", null, BotAppAccess.denial(e.db, kv2, botA, "victorsms.sms.send"));
    // Even fully enabled per bot, this version does not send unknown future capabilities.
    Policy.setTierSwitch(kv2, Policy.Tier.BROWSER, true);
    T.eq("future capability is still not sent in this version", false, gate2.preview("victorsms.sms.send", botA).allowed());
    BotAppAccess.setAppAllowed(kv2, botA, "victorsms", false);
    T.eq("victorsms app off blocks sms.send though its bit is set", false, BotAppAccess.isTaskAllowed(kv2, botA, "victorsms", "victorsms.sms.send"));

    // 11. Corrupt record reads as all off.
    Fakes.MemKV kv3 = new Fakes.MemKV();
    kv3.put("bot_app_access_" + botA, "{not json");
    T.eq("corrupt record = app off", false, BotAppAccess.isAppAllowed(kv3, botA, "browser"));
    kv3.put("bot_app_access_" + botA, "{\"apps\":{\"browser\":\"1\"},\"tasks\":{\"browser.tab.list\":1}}");
    T.eq("non-boolean values = off", false, BotAppAccess.isTaskAllowed(kv3, botA, "browser", "browser.tab.list"));

    // 12. Import paths never enable: a fresh install importing a backup gets new bots with everything off,
    // even when a stale record exists for the same numeric id.
    JSONObject backup = Backup.export(e.db);
    T.check("backup export carries no app access settings", !backup.toString().contains("bot_app_access"));
    Fakes.Env e2 = Fakes.env();
    long before2 = e2.db.count("SELECT COUNT(*) n FROM bots");
    Backup.Preview bp = Backup.apply(e2.db, backup.toString(), Backup.OnConflict.KEEP_BOTH);
    T.eq("backup import ok", true, bp.ok());
    long imported = e2.db.count("SELECT COUNT(*) n FROM bots") - before2;
    T.check("backup import created bots (" + imported + ")", imported > 0);
    Fakes.MemKV kv5 = new Fakes.MemKV();
    for (JSONObject b : e2.db.rows("SELECT id FROM bots"))
      for (String c : BrowserExec.ALL) T.eq("imported bot starts with " + c + " off", false, BotAppAccess.isTaskAllowed(kv5, b.optLong("id"), "browser", c));
    for (String f : new String[] {"Backup.java", "CharacterCard.java", "CardScreen.java", "PackInstall.java", "PackLineage.java", "Seeds.java", "Store.java"}) {
      String src = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/" + f)));
      T.check(f + " never writes per-bot app access", !src.contains("BotAppAccess.set"));
    }
    String more = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/MoreScreens.java")));
    T.check("settings screen writes per-bot switches (owner taps only)", more.contains("BotAppAccess.setAppAllowed"));

    // 13. Bot deletion cleanup: a reused id inherits nothing.
    long botC = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('Temp','','','✦',?)", Ids.uid());
    allowAll(kv, botC, "browser", BrowserExec.ALL);
    T.eq("temp bot enabled", true, BotAppAccess.isTaskAllowed(kv, botC, "browser", BrowserExec.PAGE_TYPE));
    e.db.update("DELETE FROM bots WHERE id=?", botC);
    BotAppAccess.botDeleted(kv, botC);
    long botD = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,uid) VALUES('Reused','','','✦',?)", Ids.uid());
    T.eq("deleted max id is reused by SQLite", botC, botD);
    T.eq("reused id has app off", false, BotAppAccess.isAppAllowed(kv, botD, "browser"));
    T.eq("reused id has task off", false, BotAppAccess.isTaskAllowed(kv, botD, "browser", BrowserExec.PAGE_TYPE));
    T.eq("gate refuses reused id", ActionGate.Verdict.REFUSED, gate.preview(BrowserExec.PAGE_TYPE, botD).verdict);
    // forgetMissingBots only clears ids that no longer exist.
    allowAll(kv, botA, "browser", BrowserExec.ALL);
    BotAppAccess.forgetMissingBots(kv == null ? null : e.db, kv, Arrays.asList(botA, botD));
    T.eq("forgetMissingBots keeps an existing bot", true, BotAppAccess.isTaskAllowed(kv, botA, "browser", BrowserExec.TAB_LIST));
    allowAll(kv, botD, "browser", BrowserExec.ALL);
    e.db.update("DELETE FROM bots WHERE id=?", botD);
    BotAppAccess.forgetMissingBots(e.db, kv, Collections.singletonList(botD));
    T.eq("forgetMissingBots clears a deleted bot", false, BotAppAccess.isAppAllowed(kv, botD, "browser"));

    // 14. Deletion call sites clean up (source check).
    String main = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/MainActivity.java")));
    T.check("MainActivity bot deletion clears per-bot access", main.contains("BotAppAccess.botDeleted(app.kv, botId)"));
    String packs = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/PackScreens.java")));
    T.check("pack uninstall clears per-bot access", packs.contains("avatarFiles, app.kv)"));
    String jobs = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/JobsScreen.java")));
    T.eq("every job send passes the job's bot", 4, jobs.split("VictorBots job: \" \\+ j.title, j.bot\\)", -1).length - 1);
    // (preview call shape is checked in section 15, which passes the job args for the account scope)


    // 15. Per-bot, per-app account / profile scope.
    {
      Fakes.MemKV ak = new Fakes.MemKV();
      AuditLog aa = new AuditLog(ak, () -> now);
      ActionGate ag = new ActionGate(ak, aa, () -> now).withDb(e.db);
      Rec ar = new Rec();
      Policy.setTierSwitch(ak, Policy.Tier.BROWSER, true);
      allowAll(ak, botA, "browser", BrowserExec.ALL);
      allowAll(ak, botB, "browser", BrowserExec.ALL);

      T.eq("no account list by default", 0, BotAppAccess.allowedAccounts(ak, botA, "browser").size());
      T.eq("not restricted by default", false, BotAppAccess.accountRestricted(ak, botA, "browser"));
      T.eq("default summary", "Accounts: any allowed account", BotAppAccess.accountScopeSummary(ak, botA, "browser"));
      T.eq("empty list keeps existing behaviour", ActionGate.Verdict.SENT,
          ag.execute(ar, "req-acct-0001", BrowserExec.TAB_LIST, new JSONObject(), "t", botA).verdict);
      T.eq("empty list: unknown account key still rejected by the browser contract", true, throwsIae(() ->
          ag.execute(ar, "req-acct-0002", BrowserExec.TAB_LIST, new JSONObject().put("account_id", "work"), "t", botA)));

      T.eq("save list ok", null, BotAppAccess.setAllowedAccounts(ak, botA, "browser", " Work , sim1\nWORK,, personal@example.com "));
      T.eq("normalized, trimmed, deduplicated", Arrays.asList("work", "sim1", "personal@example.com"), BotAppAccess.allowedAccounts(ak, botA, "browser"));
      T.eq("restricted now", true, BotAppAccess.accountRestricted(ak, botA, "browser"));
      T.eq("summary lists ids", "Accounts: personal@example.com, sim1, work (3 allowed)", BotAppAccess.accountScopeSummary(ak, botA, "browser"));
      T.eq("other bot unaffected", false, BotAppAccess.accountRestricted(ak, botB, "browser"));
      T.eq("other app of same bot unaffected", false, BotAppAccess.accountRestricted(ak, botA, "victorsms"));
      T.eq("switches unchanged by saving accounts", true, BotAppAccess.isTaskAllowed(ak, botA, "browser", BrowserExec.TAB_LIST));

      for (String bad : new String[] {"ok\u0001bad", "tab\there", "semi;colon", "a<b", repeat("x", 65)}) {
        T.check("invalid id rejected", BotAppAccess.setAllowedAccounts(ak, botA, "browser", bad) != null);
      }
      T.eq("rejected input leaves list unchanged", 3, BotAppAccess.allowedAccounts(ak, botA, "browser").size());
      StringBuilder many = new StringBuilder();
      for (int i = 0; i < 33; i++) many.append("acct").append(i).append(',');
      T.check("more than 32 ids rejected", BotAppAccess.setAllowedAccounts(ak, botA, "browser", many.toString()) != null);
      T.eq("too many leaves list unchanged", 3, BotAppAccess.allowedAccounts(ak, botA, "browser").size());
      T.check("bot id 0 cannot store accounts", BotAppAccess.setAllowedAccounts(ak, 0, "browser", "work") != null);
      T.check("unknown app id rejected", BotAppAccess.setAllowedAccounts(ak, botA, "Bad App", "work") != null);
      T.check("privileged prefix is not an app", BotAppAccess.setAllowedAccounts(ak, botA, "shizuku", "work") != null);
      T.eq("64-char id accepted", repeat("a", 64), BotAppAccess.normalizeAccount(repeat("a", 64)));
      T.eq("normalize trims and lower-cases", "sim 1", BotAppAccess.normalizeAccount("  SIM 1 "));
      T.eq("normalize rejects newline", null, BotAppAccess.normalizeAccount("a\nb"));
      T.eq("normalize rejects blank", null, BotAppAccess.normalizeAccount("   "));

      T.eq("account_id read", "work", BotAppAccess.accountFromArgs(new JSONObject().put("account_id", "Work")).id);
      T.eq("profile key read", "work", BotAppAccess.accountFromArgs(new JSONObject().put("profile", "work")).id);
      T.eq("sim_slot number read", "1", BotAppAccess.accountFromArgs(new JSONObject().put("sim_slot", 1)).id);
      T.eq("same value in two keys is not a conflict", BotAppAccess.AccountProblem.NONE,
          BotAppAccess.accountFromArgs(new JSONObject().put("account_id", "Work").put("profile", "work")).problem);
      T.eq("conflicting keys", BotAppAccess.AccountProblem.CONFLICT,
          BotAppAccess.accountFromArgs(new JSONObject().put("account_id", "work").put("sim_slot", "sim1")).problem);
      T.eq("blank value invalid", BotAppAccess.AccountProblem.INVALID, BotAppAccess.accountFromArgs(new JSONObject().put("account", "  ")).problem);
      T.eq("object value invalid", BotAppAccess.AccountProblem.INVALID, BotAppAccess.accountFromArgs(new JSONObject().put("account", new JSONObject())).problem);
      T.eq("array value invalid", BotAppAccess.AccountProblem.INVALID, BotAppAccess.accountFromArgs(new JSONObject().put("profile_id", new JSONArray())).problem);
      T.eq("boolean value invalid", BotAppAccess.AccountProblem.INVALID, BotAppAccess.accountFromArgs(new JSONObject().put("profile_id", true)).problem);
      T.eq("null value invalid", BotAppAccess.AccountProblem.INVALID, BotAppAccess.accountFromArgs(new JSONObject().put("profile_id", JSONObject.NULL)).problem);
      T.eq("no key missing", BotAppAccess.AccountProblem.MISSING, BotAppAccess.accountFromArgs(new JSONObject().put("limit", 3)).problem);
      T.eq("null args missing", BotAppAccess.AccountProblem.MISSING, BotAppAccess.accountFromArgs(null).problem);
      T.eq("valid key plus blank key invalid", BotAppAccess.AccountProblem.INVALID,
          BotAppAccess.accountFromArgs(new JSONObject().put("account_id", "work").put("profile", "")).problem);

      int n0 = ar.sent.size();
      ActionGate.Result rr = ag.execute(ar, "req-acct-0003", BrowserExec.TAB_LIST, new JSONObject(), "t", botA);
      T.eq("missing account denied", ActionGate.Verdict.REFUSED, rr.verdict);
      T.check("missing reason", rr.reason.startsWith("Blocked: this bot is limited to specific accounts for Victorious Browser"));
      T.eq("missing preview with args denied", ActionGate.Verdict.REFUSED, ag.preview(BrowserExec.TAB_LIST, botA, new JSONObject()).verdict);
      rr = ag.execute(ar, "req-acct-0004", BrowserExec.TAB_LIST, new JSONObject().put("account_id", "other"), "t", botA);
      T.eq("unlisted account denied", ActionGate.Verdict.REFUSED, rr.verdict);
      T.check("unlisted reason names the account", rr.reason.contains("Blocked: account other is not allowed for this bot"));
      rr = ag.execute(ar, "req-acct-0005", BrowserExec.TAB_LIST, new JSONObject().put("account_id", "work").put("profile_id", "sim9"), "t", botA);
      T.eq("conflicting keys denied", ActionGate.Verdict.REFUSED, rr.verdict);
      T.check("conflict reason", rr.reason.contains("do not match"));
      rr = ag.execute(ar, "req-acct-0006", BrowserExec.TAB_LIST, new JSONObject().put("account_id", new JSONArray()), "t", botA);
      T.eq("non-scalar account denied", ActionGate.Verdict.REFUSED, rr.verdict);
      T.eq("nothing sent by denied account requests", n0, ar.sent.size());

      rr = ag.execute(ar, "req-acct-0007", BrowserExec.TAB_LIST, new JSONObject().put("account_id", " WORK "), "t", botA);
      T.eq("listed account allowed (case-insensitive)", ActionGate.Verdict.SENT, rr.verdict);
      T.eq("listed account sent once", n0 + 1, ar.sent.size());
      T.check("account key not forwarded on the browser contract", !ar.sent.get(ar.sent.size() - 1).contains("account_id"));
      rr = ag.execute(ar, "req-acct-0008", BrowserExec.TAB_LIST, new JSONObject().put("sim_slot", "sim1").put("limit", 3), "t", botA);
      T.eq("listed via sim_slot, other args kept", ActionGate.Verdict.SENT, rr.verdict);
      T.check("limit kept", ar.sent.get(ar.sent.size() - 1).contains("\"limit\":3"));
      T.eq("preview with listed account allowed", ActionGate.Verdict.SENT, ag.preview(BrowserExec.TAB_LIST, botA, new JSONObject().put("profile", "Sim1")).verdict);

      T.eq("bot B unrestricted still sent", ActionGate.Verdict.SENT, ag.execute(ar, "req-acct-0009", BrowserExec.TAB_LIST, new JSONObject(), "t", botB).verdict);
      T.eq("untied request unaffected by bot lists", ActionGate.Verdict.SENT, ag.execute(ar, "req-acct-0010", BrowserExec.TAB_LIST, new JSONObject(), "t", 0).verdict);

      BotAppAccess.setTaskAllowed(ak, botA, BrowserExec.PAGE_READ, false);
      rr = ag.execute(ar, "req-acct-0011", BrowserExec.PAGE_READ, new JSONObject().put("account_id", "work"), "t", botA);
      T.eq("task off still refused even with listed account", ActionGate.Verdict.REFUSED, rr.verdict);
      T.check("task-off reason kept", rr.reason.contains("is off for this bot"));
      BotAppAccess.setTaskAllowed(ak, botA, BrowserExec.PAGE_READ, true);
      Policy.setTierSwitch(ak, Policy.Tier.BROWSER, false);
      rr = ag.execute(ar, "req-acct-0012", BrowserExec.TAB_LIST, new JSONObject().put("account_id", "work"), "t", botA);
      T.eq("global off still refused with listed account", ActionGate.Verdict.REFUSED, rr.verdict);
      Policy.setTierSwitch(ak, Policy.Tier.BROWSER, true);

      int n1 = ar.sent.size();
      rr = ag.execute(ar, "req-acct-retry1", BrowserExec.PAGE_SUBMIT, new JSONObject().put("ref", "el-2").put("confirmId", "c-123"), "retry", botA);
      T.eq("confirm retry without account denied", ActionGate.Verdict.REFUSED, rr.verdict);
      rr = ag.execute(ar, "req-acct-retry2", BrowserExec.PAGE_SUBMIT, new JSONObject().put("ref", "el-2").put("confirmId", "c-123").put("account_id", "other"), "retry", botA);
      T.eq("confirm retry with unlisted account denied", ActionGate.Verdict.REFUSED, rr.verdict);
      T.eq("confirm retries sent nothing", n1, ar.sent.size());
      rr = ag.execute(ar, "req-acct-retry3", BrowserExec.PAGE_SUBMIT, new JSONObject().put("ref", "el-2").put("confirmId", "c-123").put("account_id", "work"), "retry", botA);
      T.eq("confirm retry with listed account sent", ActionGate.Verdict.SENT, rr.verdict);
      T.check("retry keeps confirmId", ar.sent.get(ar.sent.size() - 1).contains("c-123"));
      T.check("retry drops account key", !ar.sent.get(ar.sent.size() - 1).contains("account_id"));

      String saved = ak.get("bot_app_access_" + botA, "");
      JSONObject corrupt = new JSONObject(saved);
      corrupt.put("accounts", new JSONObject().put("browser", "work"));
      ak.put("bot_app_access_" + botA, corrupt.toString());
      T.eq("corrupt list is restricted", true, BotAppAccess.accountRestricted(ak, botA, "browser"));
      rr = ag.execute(ar, "req-acct-0014", BrowserExec.TAB_LIST, new JSONObject().put("account_id", "work"), "t", botA);
      T.eq("corrupt list blocks", ActionGate.Verdict.REFUSED, rr.verdict);
      T.check("corrupt reason", rr.reason.contains("could not be read"));
      ak.put("bot_app_access_" + botA, saved);

      T.eq("clear ok", null, BotAppAccess.setAllowedAccounts(ak, botA, "browser", "  "));
      T.eq("cleared list unrestricted", false, BotAppAccess.accountRestricted(ak, botA, "browser"));
      T.eq("cleared: sent without account", ActionGate.Verdict.SENT, ag.execute(ar, "req-acct-0013", BrowserExec.TAB_LIST, new JSONObject(), "t", botA).verdict);
      T.eq("cleared: switches still on", true, BotAppAccess.isTaskAllowed(ak, botA, "browser", BrowserExec.TAB_LIST));

      BotAppAccess.setAllowedAccounts(ak, botA, "browser", "work");
      BotAppAccess.setAllowedAccounts(ak, botA, "victorsms", "sim1");
      BotAppAccess.botDeleted(ak, botA);
      T.eq("bot deletion clears browser accounts", 0, BotAppAccess.allowedAccounts(ak, botA, "browser").size());
      T.eq("bot deletion clears victorsms accounts", 0, BotAppAccess.allowedAccounts(ak, botA, "victorsms").size());

      BotAppAccess.setAllowedAccounts(ak, botB, "browser", "secretacct");
      JSONObject bk = Backup.export(e.db);
      T.check("backup export carries no account scopes", !bk.toString().contains("secretacct") && !bk.toString().contains("bot_app_access"));
      for (String f : new String[] {"Backup.java", "CharacterCard.java", "CardScreen.java", "PackInstall.java", "PackLineage.java", "Seeds.java", "Store.java"}) {
        String src = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/" + f)));
        T.check(f + " never writes account scopes", !src.contains("setAllowedAccounts"));
      }
      String gateSrc = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/ActionGate.java")));
      T.check("execute applies account scope through preview with args", gateSrc.contains("Result r = preview(capability, botId, args);"));
      String jobsSrc = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/JobsScreen.java")));
      T.eq("every job preview passes the job's bot and args", 2, jobsSrc.split("app\\.gate\\.preview\\(j\\.tool, j\\.bot, new JSONObject", -1).length - 1);
      String moreSrc = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("app/src/main/java/com/victorious/bots/MoreScreens.java")));
      T.check("settings screen offers Allowed accounts", moreSrc.contains("Allowed accounts") && moreSrc.contains("BotAppAccess.setAllowedAccounts"));
    }

    T.eq("schema stays v13", 13, Migrations.VERSION);
    T.done();
  }
}
