import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Read-only capability browser: inventory, per-bot effective access, filters, and no mutation. */
public final class CapabilityBrowserTest {
  static CapabilityBrowser.Entry find(List<CapabilityBrowser.Entry> all, String id) {
    for (CapabilityBrowser.Entry e : all) if (e.id.equals(id)) return e;
    return null;
  }

  static Set<String> ids(List<CapabilityBrowser.Entry> all) {
    Set<String> s = new LinkedHashSet<>();
    for (CapabilityBrowser.Entry e : all) s.add(e.id);
    return s;
  }

  static String discover(String... caps) {
    StringBuilder b = new StringBuilder("{\"v\":1,\"ok\":true,\"capabilities\":[");
    for (int i = 0; i < caps.length; i++) b.append(i > 0 ? "," : "").append("{\"id\":\"").append(caps[i]).append("\"}");
    return b.append("]}").toString();
  }

  public static void main(String[] args) throws Exception {
    Fakes.Env e = Fakes.env();
    long now = System.currentTimeMillis();
    AuditLog audit = new AuditLog(e.kv, () -> now);
    ActionGate gate = new ActionGate(e.kv, audit, () -> now).withDb(e.db);
    long bot = e.db.insert("INSERT INTO bots(name,description,instructions,avatar,profile,dca_model,uid) VALUES(?,?,?,?,?,?,?)",
        "QA Auditor", "", "", "◆", e.pc, "", Ids.uid());

    // 1. Wired capabilities are listed and grouped.
    List<CapabilityBrowser.Entry> all = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, 0, now);
    Set<String> ids = ids(all);
    T.check("device.apps.list listed", ids.contains("device.apps.list"));
    for (String c : BrowserExec.ALL) T.check("browser op listed: " + c, ids.contains(c));
    T.eq("8 browser ops", 8, BrowserExec.ALL.size());
    for (String c : IslandExec.ALL) T.check("island op listed: " + c, ids.contains(c));
    for (String c : new String[] {"shizuku.device.state", "shizuku.package.info", "shizuku.crash.lines", "shizuku.apk.install", "shizuku.permission.grant", "shizuku.permission.revoke"})
      T.check("shizuku op listed: " + c, ids.contains(c));
    T.eq("browser source", CapabilityBrowser.SRC_BROWSER, find(all, "browser.page.read").source);
    T.eq("island source", CapabilityBrowser.SRC_ISLAND, find(all, "island.apps.list").source);
    T.eq("shizuku source", CapabilityBrowser.SRC_SHIZUKU, find(all, "shizuku.device.state").source);
    T.check("mutation risk mentions Approve", find(all, "browser.page.click").risk.contains("Approve"));
    T.check("read risk says read", find(all, "browser.tab.list").risk.toLowerCase(Locale.ROOT).contains("read"));
    T.check("shizuku install risk says changes", find(all, "shizuku.apk.install").risk.contains("Changes"));
    T.check("before discover: not yet verified", find(all, "browser.tab.list").verification.startsWith("Not yet verified"));

    // 2. Defaults: optional tiers off, device list ready.
    T.eq("device list ready", CapabilityBrowser.Status.READY, find(all, "device.apps.list").status);
    T.eq("browser off by default", CapabilityBrowser.Status.OFF, find(all, "browser.page.read").status);
    T.eq("island off by default", CapabilityBrowser.Status.OFF, find(all, "island.apps.list").status);
    T.eq("shizuku off by default", CapabilityBrowser.Status.OFF, find(all, "shizuku.device.state").status);
    T.check("browser tier state says OFF", find(all, "browser.page.read").tierState.contains("OFF"));
    T.check("off reason names Capability tiers", find(all, "browser.page.read").why.contains("Capability tiers"));

    // 3. Discovered future capabilities grouped by app prefix.
    gate.recordDiscover(DcaExecCodec.parse(discover("browser.tab.list", "browser.page.read", "island.apps.list", "victorsms.sms.send", "victorsms.email.read")));
    all = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, 0, System.currentTimeMillis());
    T.check("victorsms.sms.send listed", ids(all).contains("victorsms.sms.send"));
    T.eq("victorsms source label", "VictorSMS", find(all, "victorsms.sms.send").source);
    T.eq("future capability not sent by this version", CapabilityBrowser.Status.NOT_SENT, find(all, "victorsms.sms.send").status);
    T.check("listed browser op discovered", find(all, "browser.tab.list").verification.startsWith("Discovered"));
    T.check("unlisted browser op not listed", find(all, "browser.page.click").verification.startsWith("Not listed"));
    T.check("island discovered", find(all, "island.app.set").verification.startsWith("Discovered"));
    T.eq("discover never turns browser on", CapabilityBrowser.Status.OFF, find(all, "browser.page.read").status);

    // 4. Global switches on.
    Policy.setTierSwitch(e.kv, Policy.Tier.BROWSER, true);
    Policy.setTierSwitch(e.kv, Policy.Tier.ISLAND, true);
    all = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, 0, System.currentTimeMillis());
    T.eq("browser ready globally when switch on", CapabilityBrowser.Status.READY, find(all, "browser.page.read").status);
    T.eq("island ready globally when switch on", CapabilityBrowser.Status.READY, find(all, "island.app.set").status);

    // 5. Per-bot effective access matches ActionGate.
    List<CapabilityBrowser.Entry> mine = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, bot, System.currentTimeMillis());
    T.eq("bot: browser off by default", CapabilityBrowser.Status.OFF, find(mine, "browser.page.read").status);
    T.check("bot: reason names the bot", find(mine, "browser.page.read").why.contains("QA Auditor"));
    T.check("bot: reason names app switch off", find(mine, "browser.page.read").why.contains("app switch “Victorious Browser” OFF"));
    T.check("bot: says where to turn on", find(mine, "browser.page.read").why.contains("App & task access"));
    BotAppAccess.setAppAllowed(e.kv, bot, "browser", true);
    mine = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, bot, System.currentTimeMillis());
    T.eq("bot: app on but task off", CapabilityBrowser.Status.OFF, find(mine, "browser.page.read").status);
    T.check("bot: task switch shown off", find(mine, "browser.page.read").why.contains("task switch OFF"));
    BotAppAccess.setTaskAllowed(e.kv, bot, "browser.page.read", true);
    mine = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, bot, System.currentTimeMillis());
    T.eq("bot: all three on -> ready", CapabilityBrowser.Status.READY, find(mine, "browser.page.read").status);
    T.eq("bot: other task still off", CapabilityBrowser.Status.OFF, find(mine, "browser.tab.list").status);
    Policy.setTierSwitch(e.kv, Policy.Tier.BROWSER, false);
    mine = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, bot, System.currentTimeMillis());
    T.eq("bot: global off wins over bot switches", CapabilityBrowser.Status.OFF, find(mine, "browser.page.read").status);
    T.check("bot: shizuku says per-bot switches do not apply", find(mine, "shizuku.device.state").why.contains("do not apply"));
    for (CapabilityBrowser.Entry x : mine) {
      if (!x.group.equals("DroidCommand companion capabilities")) continue;
      boolean allowed = gate.preview(x.id, bot).allowed();
      T.eq("matches ActionGate for bot: " + x.id, allowed, x.status == CapabilityBrowser.Status.READY);
    }
    List<CapabilityBrowser.Entry> glob = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, 0, System.currentTimeMillis());
    for (CapabilityBrowser.Entry x : glob) {
      if (!x.group.equals("DroidCommand companion capabilities")) continue;
      T.eq("matches ActionGate globally: " + x.id, gate.preview(x.id, 0).allowed(), x.status == CapabilityBrowser.Status.READY);
    }

    // 6. Shizuku: switch on but tier not reported -> unavailable, matching the gate.
    Policy.setTierSwitch(e.kv, Policy.Tier.SHIZUKU, true);
    glob = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, 0, System.currentTimeMillis());
    T.eq("shizuku unavailable without report", gate.preview("shizuku.device.state").allowed() ? CapabilityBrowser.Status.READY : CapabilityBrowser.Status.UNAVAILABLE,
        find(glob, "shizuku.device.state").status);

    // 7. Filters.
    glob = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, 0, System.currentTimeMillis());
    T.eq("filter all keeps everything", glob.size(), CapabilityBrowser.filter(glob, "", "", CapabilityBrowser.Filter.ALL).size());
    List<CapabilityBrowser.Entry> ready = CapabilityBrowser.filter(glob, null, null, CapabilityBrowser.Filter.READY);
    T.check("ready filter non-empty", !ready.isEmpty());
    for (CapabilityBrowser.Entry x : ready) T.eq("ready filter only ready", CapabilityBrowser.Status.READY, x.status);
    List<CapabilityBrowser.Entry> off = CapabilityBrowser.filter(glob, "", "", CapabilityBrowser.Filter.OFF);
    T.check("off filter non-empty", !off.isEmpty());
    for (CapabilityBrowser.Entry x : off) T.eq("off filter only off", CapabilityBrowser.Status.OFF, x.status);
    List<CapabilityBrowser.Entry> sms = CapabilityBrowser.filter(glob, "VICTORSMS sms.send", "", CapabilityBrowser.Filter.ALL);
    T.eq("text search is case-insensitive and matches all words", Collections.singleton("victorsms.sms.send"), ids(sms));
    List<CapabilityBrowser.Entry> src = CapabilityBrowser.filter(glob, "", CapabilityBrowser.SRC_ISLAND, CapabilityBrowser.Filter.ALL);
    T.eq("source filter island", new LinkedHashSet<>(IslandExec.ALL), ids(src));
    T.check("sources include browser", CapabilityBrowser.sources(glob).contains(CapabilityBrowser.SRC_BROWSER));
    T.eq("no match", 0, CapabilityBrowser.filter(glob, "zzz-no-such-capability", "", CapabilityBrowser.Filter.ALL).size());
    T.eq("bot list", "QA Auditor", CapabilityBrowser.botName(e.db, bot));

    // 8. Providers, PC runner and MCP stay honest.
    boolean sawProvider = false, sawPc = false;
    for (CapabilityBrowser.Entry x : glob) {
      if (x.group.equals("Model providers")) { sawProvider = true; T.check("provider row separates configured/tested", x.verification.contains("Configured:") && x.verification.contains("Tested:")); }
      if (x.group.equals("Paired PC runner")) { sawPc = true; T.check("pc runner not claimed live", !x.verification.toLowerCase(Locale.ROOT).contains("online now")); }
    }
    T.check("provider rows present", sawProvider);
    T.check("pc runner row present", sawPc);
    e.kv.put("mcp_servers", new JSONArray().put(new JSONObject().put("id", "termux").put("url", "http://127.0.0.1:8765/mcp").put("sid", 7)).toString());
    glob = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, 0, System.currentTimeMillis());
    T.check("mcp server listed", ids(glob).contains("mcp.termux"));
    T.check("mcp not verified", find(glob, "mcp.termux").verification.contains("Not yet verified"));
    mine = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, bot, System.currentTimeMillis());
    T.eq("mcp off for bot with no tools", CapabilityBrowser.Status.OFF, find(mine, "mcp.termux").status);

    // 9. Read-only: browsing changes nothing.
    Map<String, String> kvBefore = new HashMap<>(((Fakes.MemKV) e.kv).m);
    int auditBefore = audit.list().size();
    long rowsBefore = e.db.count("SELECT COUNT(*) n FROM bots");
    for (long b : new long[] {0, bot}) {
      List<CapabilityBrowser.Entry> inv = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, b, System.currentTimeMillis());
      for (CapabilityBrowser.Filter f : CapabilityBrowser.Filter.values()) CapabilityBrowser.filter(inv, "browser", "", f);
      CapabilityBrowser.sources(inv);
      CapabilityBrowser.bots(e.db);
    }
    T.eq("KV unchanged by browsing", kvBefore, new HashMap<>(((Fakes.MemKV) e.kv).m));
    T.eq("no audit entries from browsing", auditBefore, audit.list().size());
    T.eq("bots unchanged", rowsBefore, e.db.count("SELECT COUNT(*) n FROM bots"));

    String src1 = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/CapabilityBrowser.java")), StandardCharsets.UTF_8);
    String src2 = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/CapabilityBrowserScreen.java")), StandardCharsets.UTF_8);
    for (String bad : new String[] {"DcaExecSender", "ActionGate.Sender", "Runtime.getRuntime", "android.", ".execute(", "kv.put(", "setTierSwitch", "setAppAllowed", "setTaskAllowed", "recordDiscover", "RunnerClient", "java.net."})
      T.check("CapabilityBrowser.java never references " + bad, !src1.contains(bad));
    for (String bad : new String[] {"DcaExecSender", "ActionGate.Sender", "Runtime.getRuntime", ".execute(", "setTierSwitch", "setAppAllowed", "setTaskAllowed", "RunnerClient", "runAsync", "EXTRA_STREAM", "FileProvider"})
      T.check("CapabilityBrowserScreen.java never references " + bad, !src2.contains(bad));
    T.check("screen uses no colour literals", !src2.matches("(?s).*0x[fF]{2}[0-9a-fA-F]{6}.*"));
    String more = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/MoreScreens.java")), StandardCharsets.UTF_8);
    T.check("More menu links capability browser", more.contains("\"capabilities\", \"Capability browser\""));
    T.check("tiers screen links capability browser", more.contains("Capability browser (read-only)"));

    // 10. Schema stays v13.
    T.eq("schema version stays 13", 13, Migrations.VERSION);
    // Account / profile scope is shown in the per-bot view only.
    {
      List<CapabilityBrowser.Entry> before = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, bot, System.currentTimeMillis());
      T.check("bot view says any allowed account by default", find(before, "browser.page.read").why.contains("Accounts: any allowed account"));
      T.eq("save browser accounts", null, BotAppAccess.setAllowedAccounts(e.kv, bot, "browser", "work, sim1"));
      List<CapabilityBrowser.Entry> scoped = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, bot, System.currentTimeMillis());
      String why = find(scoped, "browser.page.read").why;
      T.check("bot view lists allowed accounts", why.contains("Accounts: sim1, work (2 allowed)"));
      T.check("bot view explains missing account is blocked", why.contains("missing or unlisted one is blocked"));
      T.check("other app not restricted", find(scoped, "island.apps.list").why.contains("Accounts: any allowed account"));
      List<CapabilityBrowser.Entry> global = CapabilityBrowser.inventory(e.db, e.kv, e.profiles, gate, 0, System.currentTimeMillis());
      T.check("global view has no account scope", !find(global, "browser.page.read").why.contains("Accounts:"));
      BotAppAccess.setAllowedAccounts(e.kv, bot, "browser", "");
    }

    T.done();
  }
}
