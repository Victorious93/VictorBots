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

  // ------------------------------------------------------------------ per-app account / profile scope

  /**
   * Per-bot, per-app allowed account / profile ids, stored in the same KV record as the switches
   * ({@code "accounts": {appId: [ids]}}), so the schema stays v13 and bot deletion clears them too.
   *
   * <p>Semantics: an empty or unset list for (bot, app) adds no account restriction beyond the app and
   * task switches. A non-empty list restricts: a request for that app is allowed only when it names an
   * account / profile id in the list. Ids are trimmed and compared case-insensitively (stored lower-case,
   * {@link Locale#ROOT}). A list that cannot be read counts as restricted and blocks every request.
   */
  static final int MAX_ACCOUNTS = 32;
  static final int MAX_ACCOUNT_CHARS = 64;
  /** Request argument keys that may name the account / profile, checked in this fixed order. */
  public static final List<String> ACCOUNT_KEYS =
      Collections.unmodifiableList(Arrays.asList("account_id", "profile_id", "account", "profile", "sim_slot"));

  /** Why a request's account / profile could not be read. */
  public enum AccountProblem { NONE, MISSING, CONFLICT, INVALID }

  public static final class AccountRef {
    public final String id;
    public final AccountProblem problem;

    AccountRef(String id, AccountProblem p) {
      this.id = id;
      this.problem = p;
    }
  }

  /** Characters allowed inside an account / profile id: letters, digits, space and {@code . _ - @ + : /}. */
  static boolean accountCharOk(char ch) {
    if (Character.isISOControl(ch)) return false;
    if (Character.isLetterOrDigit(ch)) return true;
    return ch == ' ' || ch == '.' || ch == '_' || ch == '-' || ch == '@' || ch == '+' || ch == ':' || ch == '/';
  }

  /**
   * Normalised (trimmed, lower-case) account / profile id, or null when {@code raw} is not usable:
   * blank, longer than {@link #MAX_ACCOUNT_CHARS}, or containing control characters, newlines or
   * characters outside the allowed set.
   */
  public static String normalizeAccount(String raw) {
    if (raw == null) return null;
    for (int i = 0; i < raw.length(); i++) if (!accountCharOk(raw.charAt(i))) return null;
    String t = raw.trim();
    if (t.isEmpty() || t.length() > MAX_ACCOUNT_CHARS) return null;
    return t.toLowerCase(Locale.ROOT);
  }

  static boolean validAppId(String appId) {
    return appId != null && appId.matches("[a-z][a-z0-9_]{0,31}") && !NOT_APPS.contains(appId);
  }

  /** Stored state of one (bot, app) account list. */
  static final class AccountList {
    final List<String> ids = new ArrayList<>();
    boolean corrupt;
  }

  static AccountList accountList(KV kv, long botId, String appId) {
    AccountList out = new AccountList();
    if (kv == null || botId <= 0 || !validAppId(appId)) return out;
    JSONObject rec = load(kv, botId);
    if (!rec.has("accounts")) return out;
    Object acc = rec.opt("accounts");
    if (!(acc instanceof JSONObject)) {
      out.corrupt = true;
      return out;
    }
    JSONObject apps = (JSONObject) acc;
    if (!apps.has(appId)) return out;
    Object v = apps.opt(appId);
    if (!(v instanceof JSONArray)) {
      out.corrupt = true;
      return out;
    }
    JSONArray a = (JSONArray) v;
    if (a.length() > MAX_ACCOUNTS) {
      out.corrupt = true;
      return out;
    }
    for (int i = 0; i < a.length(); i++) {
      Object x = a.opt(i);
      String n = x instanceof String ? normalizeAccount((String) x) : null;
      if (n == null) {
        out.corrupt = true;
        out.ids.clear();
        return out;
      }
      if (!out.ids.contains(n)) out.ids.add(n);
    }
    return out;
  }

  /** Allowed account / profile ids for (bot, app), normalised. Empty means no account restriction. */
  public static List<String> allowedAccounts(KV kv, long botId, String appId) {
    return Collections.unmodifiableList(accountList(kv, botId, appId).ids);
  }

  /** True when (bot, app) has a non-empty (or unreadable) account list, so requests must name an allowed account. */
  public static boolean accountRestricted(KV kv, long botId, String appId) {
    if (botId <= 0) return false;
    AccountList l = accountList(kv, botId, appId);
    return l.corrupt || !l.ids.isEmpty();
  }

  /**
   * Parses owner input (ids separated by commas or new lines), validates and stores it. Blank input clears
   * the list. Returns null on success, or a plain-English error when nothing was changed.
   */
  public static String setAllowedAccounts(KV kv, long botId, String appId, String input) {
    if (kv == null || botId <= 0) return "Choose a saved bot first. Nothing was changed.";
    if (!validAppId(appId)) return "Unknown app. Nothing was changed.";
    LinkedHashSet<String> ids = new LinkedHashSet<>();
    if (input != null && !input.trim().isEmpty()) {
      // A control character other than a line break inside one id is rejected, not treated as a separator.
      for (String part : input.split("[,\n\r]+", -1)) {
        if (part.trim().isEmpty()) continue;
        String n = normalizeAccount(part);
        if (n == null)
          return "“" + Redact.snippet(part.trim(), 40) + "” is not a usable account or profile id. Use up to " + MAX_ACCOUNT_CHARS
              + " letters, digits, spaces or . _ - @ + : / per id, with no control characters. Nothing was changed.";
        ids.add(n);
      }
    }
    if (ids.size() > MAX_ACCOUNTS) return "At most " + MAX_ACCOUNTS + " accounts or profiles can be allowed per app. Nothing was changed.";
    JSONObject rec = load(kv, botId);
    try {
      JSONObject apps = rec.optJSONObject("accounts");
      if (apps == null) {
        if (ids.isEmpty()) {
          if (rec.has("accounts")) rec.remove("accounts");
          save(kv, botId, rec);
          return null;
        }
        apps = new JSONObject();
        rec.put("accounts", apps);
      }
      if (ids.isEmpty()) apps.remove(appId);
      else apps.put(appId, new JSONArray(new ArrayList<>(ids)));
      if (apps.length() == 0) rec.remove("accounts");
    } catch (JSONException e) {
      return "Could not save the allowed accounts. Nothing was changed.";
    }
    save(kv, botId, rec);
    return null;
  }

  /** Owner-facing summary, for example "Accounts: any allowed account" or "Accounts: sim1, work (2 allowed)". */
  public static String accountScopeSummary(KV kv, long botId, String appId) {
    AccountList l = accountList(kv, botId, appId);
    if (l.corrupt) return "Accounts: the saved list could not be read, so every request for this app is blocked until you save it again";
    if (l.ids.isEmpty()) return "Accounts: any allowed account";
    List<String> sorted = new ArrayList<>(l.ids);
    Collections.sort(sorted);
    return "Accounts: " + String.join(", ", sorted) + " (" + sorted.size() + " allowed)";
  }

  /** Reads the account / profile id a request names. Whole numbers are read as their decimal text (for sim_slot). */
  public static AccountRef accountFromArgs(JSONObject args) {
    if (args == null) return new AccountRef(null, AccountProblem.MISSING);
    String found = null;
    boolean any = false;
    for (String k : ACCOUNT_KEYS) {
      if (!args.has(k)) continue;
      any = true;
      Object v = args.opt(k);
      String raw;
      if (v instanceof String) raw = (String) v;
      else if (v instanceof Integer || v instanceof Long) raw = v.toString();
      else return new AccountRef(null, AccountProblem.INVALID);
      String n = normalizeAccount(raw);
      if (n == null) return new AccountRef(null, AccountProblem.INVALID);
      if (found != null && !found.equals(n)) return new AccountRef(null, AccountProblem.CONFLICT);
      found = n;
    }
    if (!any) return new AccountRef(null, AccountProblem.MISSING);
    return new AccountRef(found, AccountProblem.NONE);
  }

  /** True when {@code args} carries any account / profile key. */
  public static boolean hasAccountKey(JSONObject args) {
    if (args == null) return false;
    for (String k : ACCOUNT_KEYS) if (args.has(k)) return true;
    return false;
  }

  /**
   * Copy of {@code args} without the account / profile keys. Used only after a restricted request passed the
   * account check, because this version's capability contracts (Victorious Browser, VictorLaunch Island) reject
   * unknown argument keys; the keys are VictorBots' own scope check and are not part of those contracts.
   */
  public static JSONObject withoutAccountKeys(JSONObject args) {
    if (args == null || !hasAccountKey(args)) return args;
    try {
      JSONObject c = new JSONObject(args.toString());
      for (String k : ACCOUNT_KEYS) c.remove(k);
      return c;
    } catch (JSONException e) {
      return args;
    }
  }

  /**
   * Refusal when a bot's account / profile scope for {@code capability}'s app does not allow this request,
   * or null when it does (unrestricted list, untied request, or not a per-bot app capability).
   */
  public static String accountDenial(Db db, KV kv, long botId, String capability, JSONObject args) {
    if (botId <= 0 || !isAppCapability(capability)) return null;
    String app = appIdFor(capability);
    AccountList l = accountList(kv, botId, app);
    if (!l.corrupt && l.ids.isEmpty()) return null;
    String label = appLabel(app);
    String who = botName(db, botId);
    String tail = " Change this under that bot's editor → App & task access → Allowed accounts. Nothing was sent.";
    if (l.corrupt)
      return "Blocked: " + who + "'s allowed accounts for " + label + " could not be read, so requests for this app are blocked." + tail;
    AccountRef ref = accountFromArgs(args);
    switch (ref.problem) {
      case MISSING:
        return "Blocked: this bot is limited to specific accounts for " + label + ", and this request did not name an account or profile." + tail;
      case CONFLICT:
        return "Blocked: this request names more than one account or profile for " + label + ", and they do not match." + tail;
      case INVALID:
        return "Blocked: the account or profile named in this request for " + label + " is not a usable id." + tail;
      default:
        if (l.ids.contains(ref.id)) return null;
        return "Blocked: account " + ref.id + " is not allowed for this bot (" + label + ")." + tail;
    }
  }

  private BotAppAccess() {}
}
