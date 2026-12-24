package com.victorious.bots;

import java.util.*;
import org.json.*;

/**
 * Per-bot app and task access for COMPANION_EXEC capabilities routed through DroidCommand.
 *
 * <p>Two levels, both OFF by default and stored in {@link KV} (settings, no database schema change):
 * an app-level switch per bot, and one switch per bot per task (capability). A bot may use a task only
 * when its app switch AND that task switch are both ON. These switches only narrow: the owner's global
 * tier switch in {@link Policy}, {@link ActionGate}'s own rules, DroidCommand's Allow screen and any
 * {@code requires_confirm} approval in the target app still apply on top. Discover reports, backups,
 * character cards, packs and starter bots never turn any of these switches on.
 *
 * <p>Capabilities are grouped into apps by their first dotted segment ({@code browser.page.read} ->
 * {@code browser}, {@code victorsms.sms.send} -> {@code victorsms}, {@code sms.send} -> {@code sms}).
 */
public final class BotAppAccess {
  public static final String BROWSER = "browser";
  /** Prefix for one bot's JSON record of switches. */
  static final String BOT_PREFIX = "bot_app_access_";
  /** Capabilities DroidCommand listed in discover replies (display only; never a permission). */
  static final String DISCOVERED_KEY = "bot_app_access_discovered";
  static final int MAX_DISCOVERED = 200;
  static final int MAX_CAPS_PER_APP = 64;

  /** DroidCommand's own non-privileged catalogue and the privileged tiers are not per-bot apps. */
  private static final Set<String> NOT_APPS = new HashSet<>(Arrays.asList("device", "shizuku", "root", "droidcommand"));

  private static final java.util.regex.Pattern CAP =
      java.util.regex.Pattern.compile("[a-z][a-z0-9_]{0,31}(\\.[a-z0-9_]{1,40}){1,5}");

  public static final class App {
    public final String id, label;
    public final List<String> capabilities;

    App(String id, List<String> caps) {
      this.id = id;
      this.label = appLabel(id);
      this.capabilities = Collections.unmodifiableList(caps);
    }
  }

  /** True for a well-formed dotted capability id that belongs to a per-bot app. */
  public static boolean isAppCapability(String capability) {
    if (capability == null || !CAP.matcher(capability).matches()) return false;
    return !NOT_APPS.contains(appIdFor(capability));
  }

  /** The app a dotted capability belongs to (first segment), or "" when it is not a per-bot app capability. */
  public static String appIdFor(String capability) {
    if (capability == null) return "";
    int dot = capability.indexOf('.');
    if (dot <= 0) return "";
    String p = capability.substring(0, dot);
    return p.matches("[a-z][a-z0-9_]{0,31}") ? p : "";
  }

  /** Friendly app name for known apps; otherwise the capitalised prefix. */
  public static String appLabel(String appId) {
    if (appId == null || appId.isEmpty()) return "Unknown app";
    switch (appId) {
      case "browser": return "Victorious Browser";
      case "island": return "VictorLaunch Island";
      case "victorsms": return "VictorSMS";
      case "sms": return "SMS";
      case "email": return "Email";
      case "victorfiles": return "Victorious File Manager";
      default: return Character.toUpperCase(appId.charAt(0)) + appId.substring(1);
    }
  }

  /** Owner-facing task name. */
  public static String taskLabel(String capability) {
    if (BrowserExec.isKnown(capability)) return BrowserExec.label(capability);
    return capability == null ? "" : capability;
  }

  /** True when this version of VictorBots can send this capability through {@link ActionGate} at all. */
  public static boolean sendableInThisVersion(String capability) {
    return BrowserExec.isKnown(capability);
  }

  // ------------------------------------------------------------------ reads (deny by default)

  public static boolean isAppAllowed(KV kv, long botId, String appId) {
    if (kv == null || botId <= 0 || appId == null || appId.isEmpty()) return false;
    return flag(load(kv, botId).optJSONObject("apps"), appId);
  }

  /** True only when the bot's app switch AND that task's switch are both on. */
  public static boolean isTaskAllowed(KV kv, long botId, String appId, String capabilityId) {
    if (kv == null || botId <= 0 || appId == null || capabilityId == null) return false;
    if (!appId.equals(appIdFor(capabilityId))) return false;
    JSONObject o = load(kv, botId);
    return flag(o.optJSONObject("apps"), appId) && flag(o.optJSONObject("tasks"), capabilityId);
  }

  private static boolean flag(JSONObject o, String key) {
    return o != null && Boolean.TRUE.equals(o.opt(key));
  }

  // ------------------------------------------------------------------ owner writes (UI only)

  public static void setAppAllowed(KV kv, long botId, String appId, boolean on) {
    if (botId <= 0 || appId == null || !appId.matches("[a-z][a-z0-9_]{0,31}")) return;
    JSONObject o = load(kv, botId);
    try {
      JSONObject apps = o.optJSONObject("apps");
      if (apps == null) o.put("apps", apps = new JSONObject());
      if (on) apps.put(appId, true); else apps.remove(appId);
    } catch (JSONException ignored) {
    }
    save(kv, botId, o);
  }

  public static void setTaskAllowed(KV kv, long botId, String capabilityId, boolean on) {
    if (botId <= 0 || !isAppCapability(capabilityId)) return;
    JSONObject o = load(kv, botId);
    try {
      JSONObject tasks = o.optJSONObject("tasks");
      if (tasks == null) o.put("tasks", tasks = new JSONObject());
      if (on) tasks.put(capabilityId, true); else tasks.remove(capabilityId);
    } catch (JSONException ignored) {
    }
    save(kv, botId, o);
  }

  /** Raw stored task bit, ignoring the app switch (for showing the switch position in the UI only). */
  public static boolean taskSwitchOn(KV kv, long botId, String capabilityId) {
    if (botId <= 0 || capabilityId == null) return false;
    return flag(load(kv, botId).optJSONObject("tasks"), capabilityId);
  }

  // ------------------------------------------------------------------ deletion

  /** Forgets every per-bot app/task switch of a deleted bot, so a later bot that reuses its id inherits nothing. */
  public static void botDeleted(KV kv, long botId) {
    if (kv == null || botId <= 0) return;
    kv.put(BOT_PREFIX + botId, "");
  }

  /** Forgets switches of every bot id that no longer exists in {@code bots}. */
  public static void forgetMissingBots(Db db, KV kv, Collection<Long> candidates) {
    if (db == null || kv == null || candidates == null) return;
    for (Long id : candidates) if (id != null && id > 0 && db.count("SELECT COUNT(*) n FROM bots WHERE id=?", id) == 0) botDeleted(kv, id);
  }

  // ------------------------------------------------------------------ discovered capabilities (display only)

  /** Records dotted app capabilities from a discover reply for the settings screen. Never enables anything. */
  public static void recordDiscovered(KV kv, Collection<String> caps) {
    if (kv == null || caps == null) return;
    LinkedHashSet<String> all = new LinkedHashSet<>(discovered(kv));
    for (String c : caps) if (isAppCapability(c)) all.add(c);
    JSONArray a = new JSONArray();
    int n = 0;
    for (String c : all) {
      if (n++ >= MAX_DISCOVERED) break;
      a.put(c);
    }
    kv.put(DISCOVERED_KEY, a.toString());
  }

  static List<String> discovered(KV kv) {
    List<String> out = new ArrayList<>();
    String raw = kv.get(DISCOVERED_KEY, "");
    if (raw == null || raw.isEmpty()) return out;
    try {
      JSONArray a = new JSONArray(raw);
      for (int i = 0; i < a.length() && out.size() < MAX_DISCOVERED; i++) {
        String c = a.optString(i);
        if (isAppCapability(c) && !out.contains(c)) out.add(c);
      }
    } catch (JSONException ignored) {
    }
    return out;
  }

  /**
   * Apps and tasks to show for a bot: always Victorious Browser with its 8 tasks, plus every app and
   * capability DroidCommand listed in discover replies (for example future {@code victorsms.*} tasks).
   */
  public static List<App> appsFor(KV kv) {
    Map<String, List<String>> byApp = new LinkedHashMap<>();
    byApp.put(BROWSER, new ArrayList<>(BrowserExec.ALL));
    List<String> seen = new ArrayList<>(discovered(kv));
    // Also keep showing capabilities this bot already has a stored switch for.
    for (Map.Entry<String, List<String>> e : byApp.entrySet()) seen.removeAll(e.getValue());
    for (String c : seen) {
      String app = appIdFor(c);
      List<String> l = byApp.get(app);
      if (l == null) byApp.put(app, l = new ArrayList<>());
      if (!l.contains(c) && l.size() < MAX_CAPS_PER_APP) l.add(c);
    }
    List<App> out = new ArrayList<>();
    for (Map.Entry<String, List<String>> e : byApp.entrySet()) {
      List<String> l = e.getValue();
      Collections.sort(l, (x, y) -> {
        int gx = group(x), gy = group(y);
        return gx != gy ? Integer.compare(gx, gy) : Integer.compare(order(x), order(y)) != 0 ? Integer.compare(order(x), order(y)) : x.compareTo(y);
      });
      out.add(new App(e.getKey(), l));
    }
    return out;
  }

  private static int group(String cap) {
    return BrowserExec.isKnown(cap) && BrowserExec.isMutation(cap) ? 1 : 0;
  }

  private static int order(String cap) {
    int i = BrowserExec.ALL.indexOf(cap);
    return i < 0 ? Integer.MAX_VALUE : i;
  }

  // ------------------------------------------------------------------ enforcement helper

  /**
   * Refusal reason when a bot's own switches do not allow {@code capability}, or null when they do
   * (or when the request is not tied to a bot, or the capability is not a per-bot app capability).
   */
  public static String denial(Db db, KV kv, long botId, String capability) {
    if (botId <= 0 || !isAppCapability(capability)) return null;
    String app = appIdFor(capability);
    if (isTaskAllowed(kv, botId, app, capability)) return null;
    String bot = botName(db, botId);
    String where = " Open that bot's editor → App & task access (or More → Capability tiers → App & task access for one bot)";
    if (!isAppAllowed(kv, botId, app))
      return "App & task access: " + bot + " is not allowed to use " + appLabel(app) + ". Every app is off for every bot until you allow it." + where + " and turn on “Allow this bot to use " + appLabel(app) + "” and the task “" + capability + "”. Nothing was sent.";
    return "App & task access: " + bot + " may use " + appLabel(app) + ", but the task “" + capability + "” is off for this bot. Every task is off until you turn it on." + where + " and turn on “" + capability + "” for " + appLabel(app) + ". Nothing was sent.";
  }

  static String botName(Db db, long botId) {
    try {
      JSONObject b = db == null ? null : db.one("SELECT name FROM bots WHERE id=?", botId);
      if (b != null && !b.optString("name").isEmpty()) return "bot “" + Redact.snippet(b.optString("name"), 80) + "”";
    } catch (RuntimeException ignored) {
    }
    return "bot #" + botId;
  }

  // ------------------------------------------------------------------ storage

  private static JSONObject load(KV kv, long botId) {
    String raw = kv.get(BOT_PREFIX + botId, "");
    if (raw == null || raw.isEmpty()) return new JSONObject();
    try {
      return new JSONObject(raw);
    } catch (JSONException e) {
      return new JSONObject(); // unreadable record = everything off
    }
  }

  private static void save(KV kv, long botId, JSONObject o) {
    kv.put(BOT_PREFIX + botId, o.toString());
  }

  private BotAppAccess() {}
}
