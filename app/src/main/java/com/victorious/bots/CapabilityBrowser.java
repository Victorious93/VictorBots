package com.victorious.bots;

import java.util.*;
import org.json.*;

/**
 * Read-only capability browser: one inventory of what VictorBots can and cannot ask for right now.
 *
 * <p>It only reads settings ({@link KV}), saved discover reports ({@link Tiers}, {@link BotAppAccess}),
 * provider profiles and saved PC capacity snapshots. It never turns a tier or a per-bot switch on,
 * never writes anything, and never sends a request: every "would it be sent" answer comes from
 * {@link ActionGate#preview(String, long)}, the same decision {@link ActionGate} enforces, so the
 * browser cannot contradict enforcement.
 *
 * <p>Three kinds of truth are kept apart: <b>configured</b> (what the owner set up or switched on),
 * <b>discovered / tested</b> (what DroidCommand reported or what a test the owner ran recorded) and
 * <b>not yet verified</b> (nothing saved says either way). Nothing here claims a live status.
 */
public final class CapabilityBrowser {
  public enum Status {
    READY("Ready"),
    OFF("Off"),
    UNAVAILABLE("Unavailable"),
    NOT_SENT("Not sent by this version"),
    INFO("Info");

    public final String label;

    Status(String l) {
      label = l;
    }
  }

  public enum Filter {
    ALL("All"),
    READY("Ready"),
    OFF("Off");

    public final String label;

    Filter(String l) {
      label = l;
    }
  }

  public static final String SRC_DROIDCOMMAND = "DroidCommand AI";
  public static final String SRC_BROWSER = "Victorious Browser";
  public static final String SRC_ISLAND = "VictorLaunch Island";
  public static final String SRC_SHIZUKU = Policy.Tier.SHIZUKU.label + " (through DroidCommand)";
  public static final String SRC_ROOT = "Root (through DroidCommand)";
  public static final String SRC_PC = "Paired PC runner";
  public static final String SRC_PROVIDER = "Model providers";
  public static final String SRC_MCP = "MCP servers on this phone";

  public static final class Entry {
    public final String source, id, name, risk, tierState, verification, why;
    public final Status status;
    /** Group heading used for ordering and display. */
    public final String group;

    Entry(String group, String source, String id, String name, String risk, String tierState, String verification, Status status, String why) {
      this.group = group;
      this.source = source;
      this.id = id;
      this.name = name;
      this.risk = risk;
      this.tierState = tierState;
      this.verification = verification;
      this.status = status;
      this.why = why;
    }

    String haystack() {
      return (group + " " + source + " " + id + " " + name + " " + risk + " " + tierState + " " + verification + " " + status.label + " " + why)
          .toLowerCase(Locale.ROOT);
    }
  }

  public static final class Bot {
    public final long id;
    public final String name;

    Bot(long id, String name) {
      this.id = id;
      this.name = name;
    }
  }

  /** Bots that can be picked for the per-bot view, in id order. */
  public static List<Bot> bots(Db db) {
    List<Bot> out = new ArrayList<>();
    if (db == null) return out;
    for (JSONObject b : db.rows("SELECT id,name FROM bots ORDER BY id")) out.add(new Bot(b.optLong("id"), b.optString("name")));
    return out;
  }

  public static String botName(Db db, long botId) {
    for (Bot b : bots(db)) if (b.id == botId) return b.name.isEmpty() ? "bot #" + botId : b.name;
    return "bot #" + botId;
  }

  static String tierState(KV kv, Policy.Tier t) {
    if (t == null) return "No tier: VictorBots does not recognise this capability";
    if (t == Policy.Tier.NON_ROOT) return "Non-root tier: always on";
    return t.label + " switch: " + (Policy.tierSwitchOn(kv, t) ? "ON" : "OFF") + " (off by default)";
  }

  static String when(long ms) {
    if (ms <= 0) return "never";
    return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(ms));
  }

  /** Discovery note for one DroidCommand capability, from the saved discover report only. */
  static String discovery(Tiers.Report rep, String cap, long now) {
    if (rep.checkedAt <= 0) return "Not yet verified: DroidCommand has not been asked what it offers.";
    boolean stale = now - rep.checkedAt > Tiers.FRESH_MS || now < rep.checkedAt - 60_000;
    String at = " (last asked " + when(rep.checkedAt) + (stale ? ", old report" : "") + ")";
    if (BrowserExec.isKnown(cap))
      return (rep.browserCapabilities.contains(cap) ? "Discovered: DroidCommand listed it" : "Not listed by DroidCommand") + at;
    if (IslandExec.isKnown(cap))
      return (rep.islandListed ? "Discovered: DroidCommand listed VictorLaunch Island app control" : "Not listed by DroidCommand") + at;
    if (cap.startsWith("shizuku.")) {
      Tiers.Status s = rep.of(Policy.Tier.SHIZUKU, now);
      return Policy.Tier.SHIZUKU.label + " tier reported by DroidCommand: " + s.label.toLowerCase(Locale.ROOT) + at;
    }
    if ("device.apps.list".equals(cap)) return "DroidCommand's own read-only catalogue; last discover reply" + at;
    return "Discovered: DroidCommand listed it in a discover reply" + at;
  }

  static String risk(String cap) {
    if ("device.apps.list".equals(cap)) return "Read-only. DroidCommand asks you to Allow it.";
    if (BrowserExec.isKnown(cap))
      return BrowserExec.isMutation(cap)
          ? "Changes the page. Needs Allow in DroidCommand and Approve inside Victorious Browser."
          : "Read or navigate. Needs Allow in DroidCommand." + (BrowserExec.PAGE_READ.equals(cap) ? " Page text is treated as untrusted outside content." : "");
    if (IslandExec.isKnown(cap))
      return IslandExec.isChange(cap)
          ? "Changes an app inside Island. Needs Allow in DroidCommand, and VictorLaunch asks again."
          : "Read-only list of Island apps. Needs Allow in DroidCommand.";
    if (ActionGate.isSendablePrivileged(cap)) return Policy.Tier.SHIZUKU.label + " read-only diagnostic. Needs Allow in DroidCommand.";
    if (ActionGate.isChangingPrivileged(cap)) return "Changes the phone. Needs Allow in DroidCommand and DroidCommand's own approval.";
    if (cap.startsWith("root.")) return "Root action. This version of VictorBots never sends root actions.";
    return "Unknown to this version. Listed by DroidCommand for display only; VictorBots does not send it.";
  }

  static String opName(String cap) {
    if (BrowserExec.isKnown(cap)) return BrowserExec.label(cap);
    switch (cap) {
      case "device.apps.list": return "List installed apps (read-only)";
      case "island.apps.list": return "List apps inside Island (read-only)";
      case "island.app.set": return "Freeze, unfreeze, hide or unhide an Island app";
      case "island.app.permission": return "Set a runtime permission for an Island app";
      case "shizuku.device.state": return "Device state (read-only)";
      case "shizuku.package.info": return "App info for one package (read-only)";
      case "shizuku.crash.lines": return "Recent crash lines for one package (read-only)";
      case "shizuku.apk.install": return "Install an APK you pick and approve";
      case "shizuku.permission.grant": return "Grant a runtime permission";
      case "shizuku.permission.revoke": return "Revoke a runtime permission";
      default: return cap;
    }
  }

  static String sourceOf(String cap) {
    if (BrowserExec.isKnown(cap)) return SRC_BROWSER;
    if (IslandExec.isKnown(cap)) return SRC_ISLAND;
    if (cap.startsWith("shizuku.")) return SRC_SHIZUKU;
    if (cap.startsWith("root.")) return SRC_ROOT;
    if ("device.apps.list".equals(cap)) return SRC_DROIDCOMMAND;
    String app = BotAppAccess.appIdFor(cap);
    return app.isEmpty() ? SRC_DROIDCOMMAND : BotAppAccess.appLabel(app);
  }

  /** Full inventory. {@code botId <= 0} shows the global view; otherwise effective access for that bot. */
  public static List<Entry> inventory(Db db, KV kv, Profiles profiles, ActionGate gate, long botId, long now) {
    List<Entry> out = new ArrayList<>();
    Tiers.Report rep = Tiers.load(kv);

    LinkedHashSet<String> caps = new LinkedHashSet<>();
    caps.add("device.apps.list");
    caps.addAll(BrowserExec.ALL);
    caps.addAll(IslandExec.ALL);
    caps.addAll(new TreeSet<>(ActionGate.SHIZUKU_READ_ONLY));
    caps.add("shizuku.apk.install");
    caps.add("shizuku.permission.grant");
    caps.add("shizuku.permission.revoke");
    for (BotAppAccess.App a : BotAppAccess.appsFor(kv)) caps.addAll(a.capabilities);

    for (String cap : caps) {
      Policy.Tier t = ActionGate.tierFor(cap);
      ActionGate.Result global = gate.preview(cap, 0);
      ActionGate.Result eff = botId > 0 ? gate.preview(cap, botId) : global;
      Status st;
      String why;
      if (eff.allowed()) {
        st = Status.READY;
        why = "VictorBots would hand this to DroidCommand, which still asks you to Allow it.";
      } else if (t == null || (t == Policy.Tier.ROOT) || (t == Policy.Tier.SHIZUKU && !ActionGate.isSendablePrivileged(cap) && !ActionGate.isChangingPrivileged(cap))) {
        st = Status.NOT_SENT;
        why = eff.reason;
      } else if (eff.verdict == ActionGate.Verdict.UNAVAILABLE) {
        st = Status.UNAVAILABLE;
        why = eff.reason;
      } else {
        st = Status.OFF;
        why = eff.reason;
      }
      if (botId > 0) {
        String scope;
        if (BotAppAccess.isAppCapability(cap)) {
          String app = BotAppAccess.appIdFor(cap);
          scope = "For " + botName(db, botId) + ": app switch “" + BotAppAccess.appLabel(app) + "” "
              + (BotAppAccess.isAppAllowed(kv, botId, app) ? "ON" : "OFF") + ", task switch " + (BotAppAccess.taskSwitchOn(kv, botId, cap) ? "ON" : "OFF")
              + " (both off by default). " + BotAppAccess.accountScopeSummary(kv, botId, app)
              + (BotAppAccess.accountRestricted(kv, botId, app)
                  ? ". A request from this bot must name one of these accounts or profiles (account_id, profile_id, account, profile or sim_slot); a missing or unlisted one is blocked. "
                  : ". ");
        } else {
          scope = "For " + botName(db, botId) + ": per-bot app switches do not apply to this capability; only the global rules decide. ";
        }
        why = scope + why;
      }
      String tier = tierState(kv, t);
      out.add(new Entry("DroidCommand companion capabilities", sourceOf(cap), cap, opName(cap), risk(cap), tier, discovery(rep, cap, now), st, why));
    }

    // Global tier switches.
    for (Policy.Tier t : Policy.Tier.values()) {
      Tiers.Status s = rep.of(t, now);
      boolean on = Policy.tierSwitchOn(kv, t);
      Status st = t == Policy.Tier.NON_ROOT ? Status.READY : !on ? Status.OFF : s == Tiers.Status.AVAILABLE ? Status.READY : Status.UNAVAILABLE;
      String why = t == Policy.Tier.NON_ROOT ? "Always on."
          : !on ? "Off. Turn it on under More → Capability tiers if you want VictorBots to consider these actions."
          : s == Tiers.Status.AVAILABLE ? "On, and DroidCommand reports this tier as available."
          : "On, but DroidCommand reports this tier as " + s.label.toLowerCase(Locale.ROOT) + ".";
      out.add(new Entry("Global tier switches", "VictorBots", "tier." + t.id, t.label + " tier", "Owner switch. Discover reports never turn it on.",
          tierState(kv, t), "DroidCommand report: " + s.label + (rep.checkedAt <= 0 ? " (not asked yet)" : " (last asked " + when(rep.checkedAt) + ")"), st, why));
    }

    pcAndProviders(kv, profiles, botId, now, out);
    mcp(db, kv, botId, out);
    return out;
  }

  static void pcAndProviders(KV kv, Profiles profiles, long botId, long now, List<Entry> out) {
    if (profiles == null) return;
    for (Profile p : profiles.all()) {
      String src = p.kindLabel() + " profile “" + p.name + "”";
      if (p.kind == Policy.Kind.PC) {
        boolean runner = p.runner() != null;
        ResourceScheduler.DeviceCapacity snap = runner ? ResourceScheduler.loadDeviceSnapshot(kv, "pc:" + p.id) : null;
        String ver;
        Status st;
        String why;
        if (!runner) {
          ver = "Not configured: this PC profile has no runner URL.";
          st = Status.OFF;
          why = "PC jobs need a runner URL on the profile (More → Providers).";
        } else if (snap == null || snap.measuredAtMs <= 0) {
          ver = "Configured. Not yet verified: no saved runner report on this phone.";
          st = Status.INFO;
          why = "Opening a PC job form or refreshing PC capacity saves a report. This screen never contacts the PC.";
        } else {
          boolean fresh = snap.isFresh(now);
          StringBuilder b = new StringBuilder(fresh ? "Discovered: saved runner report from " : "Saved runner report is stale (from ");
          b.append(when(snap.measuredAtMs)).append(fresh ? "" : ")").append(". ");
          b.append("Memory: ").append(snap.availableMemoryMb == null ? "unknown" : snap.availableMemoryMb + " MiB free").append(". ");
          b.append("Models: ").append(snap.models == null ? "unknown" : snap.models.isEmpty() ? "none reported" : String.join(", ", new TreeSet<>(snap.models))).append(". ");
          b.append("Battery: ").append(snap.batteryPct == null ? "unknown" : snap.batteryPct + "%").append(". Thermal: ").append(snap.thermal.name().toLowerCase(Locale.ROOT)).append(".");
          ver = b.toString();
          st = Status.INFO;
          why = "A saved report is not a live check. Jobs still go through your approvals.";
        }
        out.add(new Entry("Paired PC runner", SRC_PC, "pc.runner." + p.id, src, "Runs jobs on your PC after you approve them.", runner ? "Runner configured" : "Runner not configured", ver, st, why));
      }
      for (CapabilityReport.Row r : CapabilityReport.build(p)) {
        boolean tested = r.tested.startsWith("passed");
        boolean failed = r.tested.startsWith("failed");
        String ver = "Configured: " + r.configured + ". Advertised: " + r.advertised + ". Tested: " + r.tested
            + (tested || failed ? "" : " (not yet verified)");
        Status st = failed ? Status.UNAVAILABLE : r.usable ? Status.READY : Status.OFF;
        out.add(new Entry("Model providers", SRC_PROVIDER, "provider." + p.id + "." + r.name.toLowerCase(Locale.ROOT).replace(' ', '_'), src + " · " + r.name,
            "Model feature. Your policy decides who may receive text.", "Configured: " + r.configured, ver, st,
            failed ? "The last test you ran failed." : r.usable ? "Turned on or always available for this profile." : "Turned off for this profile (More → Providers)."));
      }
    }
  }

  static void mcp(Db db, KV kv, long botId, List<Entry> out) {
    for (McpTools.Server s : McpTools.servers(kv)) {
      String ver = "Configured: server “" + s.id + "” at " + s.host() + ". Not yet verified here: this screen never contacts the server, and tool lists are not saved.";
      String why = "Bots use only tools you chose for them, and every call asks you first unless a read-only tool was set to run without asking.";
      if (botId > 0 && db != null) {
        McpTools.Grant g = McpTools.grant(db, botId, s);
        why = "For " + botName(db, botId) + ": " + (g.tools.isEmpty() ? "no tools chosen." : g.tools.size() + " tool(s) chosen: " + String.join(", ", new TreeSet<>(g.tools))
            + (g.noAsk.isEmpty() ? "." : "; without asking: " + String.join(", ", new TreeSet<>(g.noAsk)) + ".")) + " " + why;
      }
      out.add(new Entry("MCP servers on this phone", SRC_MCP, "mcp." + s.id, "MCP server “" + s.id + "”", "Tool calls ask you first.", "Per-bot tool choice", ver,
          botId > 0 && db != null && McpTools.grant(db, botId, s).tools.isEmpty() ? Status.OFF : Status.INFO, why));
    }
  }

  /** Text search (all words must match), optional source, and status filter. */
  public static List<Entry> filter(List<Entry> all, String query, String source, Filter f) {
    List<Entry> out = new ArrayList<>();
    String[] words = query == null ? new String[0] : query.toLowerCase(Locale.ROOT).trim().split("\\s+");
    for (Entry e : all) {
      if (source != null && !source.isEmpty() && !source.equals(e.source) && !source.equals(e.group)) continue;
      if (f == Filter.READY && e.status != Status.READY) continue;
      if (f == Filter.OFF && e.status != Status.OFF) continue;
      String hay = e.haystack();
      boolean ok = true;
      for (String w : words) if (!w.isEmpty() && !hay.contains(w)) ok = false;
      if (ok) out.add(e);
    }
    return out;
  }

  /** Distinct sources in inventory order, for the source filter. */
  public static List<String> sources(List<Entry> all) {
    LinkedHashSet<String> s = new LinkedHashSet<>();
    for (Entry e : all) s.add(e.source);
    return new ArrayList<>(s);
  }

  public static int count(List<Entry> all, Status s) {
    int n = 0;
    for (Entry e : all) if (e.status == s) n++;
    return n;
  }

  private CapabilityBrowser() {}
}
