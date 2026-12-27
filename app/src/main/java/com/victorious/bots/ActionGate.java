package com.victorious.bots;

import java.util.*;
import org.json.JSONObject;

/**
 * The single choke point for anything VictorBots sends over DroidCommand's COMPANION_EXEC contract.
 * Nothing else may build an exec request or hand one to the transport ({@code ActionGateTest}
 * source-scans for that). Every decision is audited.
 *
 * <p>Non-privileged capabilities (the allow-list below) are sent exactly as before. Known Victorious
 * Browser capabilities ({@link BrowserExec}) are gated by the owner's {@link Policy.Tier#BROWSER}
 * switch (OFF by default; never enabled by a discover report) and validated before sending; VictorLaunch Island
 * app control ({@link IslandExec}) works the same way under the {@link Policy.Tier#ISLAND} switch. A request
 * tied to a bot must also pass that bot's per-bot {@link BotAppAccess} app and task switches (OFF by
 * default), which only narrow access. Named read-only Shizuku capabilities ({@link #SHIZUKU_READ_ONLY},
 * Victorious's pick on 22 Dec 2026) are sent only when the owner's Shizuku switch is on AND DroidCommand
 * reports the Shizuku tier as available, with only the arguments {@link #validateShizukuArgs} allows. The changing actions,
 * APK install and runtime permission grant or revoke ({@link #SHIZUKU_CHANGING}), go out under the same conditions. Anything else is treated as privileged or
 * unknown and is NEVER sent by this version: with the tier switch off it is refused, and with the switch
 * on it is "unavailable". Privileged execution is DroidCommand's job (its own Allow screen, plus its own
 * approval for the tool); VictorBots has no Shizuku API, no su and no root code.
 */
public final class ActionGate {
  /** Delivers one request JSON to DroidCommand. Implemented once, in {@code DcaExecSender}. */
  public interface Sender {
    void deliver(String requestJson) throws Exception;
  }

  public enum Verdict {
    SENT,
    REFUSED,
    UNAVAILABLE
  }

  public static final class Result {
    public final Verdict verdict;
    /** The tier the capability needs, or null when VictorBots does not recognise the capability. */
    public final Policy.Tier tier;
    public final String reason;

    Result(Verdict v, Policy.Tier t, String r) {
      verdict = v;
      tier = t;
      reason = r;
    }

    /** True when the request is (or would be) handed to DroidCommand. */
    public boolean allowed() {
      return verdict == Verdict.SENT;
    }
  }

  /** Capabilities VictorBots knows need no privilege (DroidCommand's own read-only catalogue). */
  private static final Set<String> NON_PRIVILEGED = new HashSet<>(Collections.singletonList("device.apps.list"));

  /**
   * Read-only diagnostics DroidCommand runs through its own Shizuku service (droidcommand-AI COMPANION_EXEC
   * `ShizukuExecCapabilities`). {@code shizuku.device.state} takes no arguments; {@code shizuku.package.info} and
   * {@code shizuku.crash.lines} take exactly one, {@code package}, an Android package name. Nothing that installs, grants or changes anything is here.
   */
  static final Set<String> SHIZUKU_READ_ONLY = new HashSet<>(Arrays.asList("shizuku.device.state", "shizuku.package.info", "shizuku.crash.lines"));

  /**
   * Shizuku actions that change the phone, in the owner's order (diagnostics first, then APK install, then permissions).
   * {@code shizuku.apk.install} takes exactly {@code package} and {@code sha256}; DroidCommand then asks the owner to pick
   * the APK and turns Allow on only when the file's SHA-256 and package match. VictorBots never sends a file or a path.
   * {@code shizuku.permission.grant} and {@code shizuku.permission.revoke} take exactly {@code package} and
   * {@code permission}, and the permission must be in {@link #RUNTIME_PERMISSIONS}.
   */
  static final Set<String> SHIZUKU_CHANGING = new HashSet<>(Arrays.asList("shizuku.apk.install", "shizuku.permission.grant", "shizuku.permission.revoke"));

  /**
   * The runtime ("dangerous") permissions DroidCommand will grant or revoke, the ones Android itself shows an Allow dialog
   * for. Must match droidcommand-AI's {@code RuntimePermissions.ALLOWED}; DroidCommand checks again before it runs anything.
   * Development permissions such as WRITE_SECURE_SETTINGS are never sent.
   */
  static final Set<String> RUNTIME_PERMISSIONS;

  static {
    Set<String> p = new HashSet<>();
    for (String name : new String[] {
        "READ_CALENDAR", "WRITE_CALENDAR", "CAMERA", "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS",
        "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "ACCESS_MEDIA_LOCATION",
        "RECORD_AUDIO", "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "CALL_PHONE", "ANSWER_PHONE_CALLS", "USE_SIP",
        "ACCEPT_HANDOVER", "READ_CALL_LOG", "WRITE_CALL_LOG", "BODY_SENSORS", "BODY_SENSORS_BACKGROUND",
        "ACTIVITY_RECOGNITION", "SEND_SMS", "RECEIVE_SMS", "READ_SMS", "RECEIVE_WAP_PUSH", "RECEIVE_MMS",
        "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO",
        "READ_MEDIA_VISUAL_USER_SELECTED", "POST_NOTIFICATIONS", "NEARBY_WIFI_DEVICES", "BLUETOOTH_SCAN",
        "BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE", "UWB_RANGING"}) {
      p.add("android.permission." + name);
    }
    RUNTIME_PERMISSIONS = Collections.unmodifiableSet(p);
  }

  private static final java.util.regex.Pattern SHA256_HEX = java.util.regex.Pattern.compile("^[0-9a-f]{64}$");

  /** Same rule DroidCommand applies before it runs anything ({@code PrivilegedNames.isSafeAndroidName}). */
  private static final java.util.regex.Pattern ANDROID_NAME = java.util.regex.Pattern.compile("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$");

  /** Throws IllegalArgumentException (nothing is sent) unless the arguments are exactly what the capability takes. */
  static void validateShizukuArgs(String capability, JSONObject args) {
    int n = args == null ? 0 : args.length();
    if ("shizuku.package.info".equals(capability) || "shizuku.crash.lines".equals(capability)) {
      Object pkg = n == 1 ? args.opt("package") : null;
      if (!(pkg instanceof String) || ((String) pkg).length() < 3 || ((String) pkg).length() > 256 || !ANDROID_NAME.matcher((String) pkg).matches())
        throw new IllegalArgumentException("“" + capability + "” takes one argument, package, an app's package name such as com.example.app. Nothing was sent.");
      return;
    }
    if ("shizuku.apk.install".equals(capability)) {
      Object pkg = n == 2 ? args.opt("package") : null;
      Object sha = n == 2 ? args.opt("sha256") : null;
      if (!(pkg instanceof String) || ((String) pkg).length() < 3 || ((String) pkg).length() > 256 || !ANDROID_NAME.matcher((String) pkg).matches()
          || !(sha instanceof String) || !SHA256_HEX.matcher((String) sha).matches())
        throw new IllegalArgumentException("“" + capability + "” takes two arguments: package (such as com.example.app) and sha256 (64 lower-case hex characters). Nothing was sent.");
      return;
    }
    if ("shizuku.permission.grant".equals(capability) || "shizuku.permission.revoke".equals(capability)) {
      Object pkg = n == 2 ? args.opt("package") : null;
      Object perm = n == 2 ? args.opt("permission") : null;
      if (!(pkg instanceof String) || ((String) pkg).length() < 3 || ((String) pkg).length() > 256 || !ANDROID_NAME.matcher((String) pkg).matches()
          || !(perm instanceof String) || !RUNTIME_PERMISSIONS.contains(perm))
        throw new IllegalArgumentException("“" + capability + "” takes two arguments: package (such as com.example.app) and permission, "
            + "a runtime permission such as android.permission.CAMERA. Other permissions are never sent. Nothing was sent.");
      return;
    }
    if (n > 0) throw new IllegalArgumentException("“" + capability + "” takes no arguments. Nothing was sent.");
  }

  /** True for a Shizuku action this version may send that changes the phone (after the switch, a fresh report and two Allow taps). */
  public static boolean isChangingPrivileged(String capability) {
    return capability != null && SHIZUKU_CHANGING.contains(capability);
  }

  /** True for a privileged capability this version may send (read only, after the owner's switch and a fresh report). */
  public static boolean isSendablePrivileged(String capability) {
    return capability != null && SHIZUKU_READ_ONLY.contains(capability);
  }

  private final KV kv;
  private final AuditLog audit;
  private final java.util.function.LongSupplier clock;
  /** Optional; used only to name the bot in per-bot refusal messages. */
  private Db db;

  public ActionGate(KV kv, AuditLog audit, java.util.function.LongSupplier clock) {
    this.kv = kv;
    this.audit = audit;
    this.clock = clock;
  }

  /** Lets refusal messages name the bot. Does not change any decision. */
  public ActionGate withDb(Db db) {
    this.db = db;
    return this;
  }

  /** The tier a capability needs, or null if unknown (unknown is handled as privileged). */
  public static Policy.Tier tierFor(String capability) {
    if (capability == null) return null;
    if (NON_PRIVILEGED.contains(capability)) return Policy.Tier.NON_ROOT;
    if (BrowserExec.isKnown(capability)) return Policy.Tier.BROWSER;
    if (IslandExec.isKnown(capability)) return Policy.Tier.ISLAND;
    if (capability.startsWith("shizuku.")) return Policy.Tier.SHIZUKU;
    if (capability.startsWith("root.")) return Policy.Tier.ROOT;
    return null;
  }

  /** Decision only: no audit entry, nothing sent. Safe to call to decide what a screen offers. */
  public Result preview(String capability) {
    return preview(capability, 0);
  }

  /**
   * As {@link #preview(String)}, for a request tied to a bot. When {@code botId > 0} and the capability
   * belongs to a per-bot app, the bot's own {@link BotAppAccess} app and task switches must also be on.
   * Those switches only narrow: they are checked after the global tier decision and can never allow
   * something the global decision refuses.
   */
  public Result preview(String capability, long botId) {
    Result r = globalPreview(capability);
    if (botId > 0 && r.allowed()) {
      String why = BotAppAccess.denial(db, kv, botId, capability);
      if (why != null) return new Result(Verdict.REFUSED, r.tier, why);
    }
    return r;
  }

  /**
   * As {@link #preview(String, long)}, for a request whose arguments are known. When {@code botId > 0} and the
   * bot has a non-empty account / profile list for the capability's app, the request must name one of those
   * accounts ({@link BotAppAccess#accountDenial}); otherwise it is refused. The account scope only narrows.
   * {@link #preview(String, long)} has no arguments, so it answers for the switches only; callers that know the
   * arguments (job screens) use this overload, and {@link #execute} always applies the account scope.
   */
  public Result preview(String capability, long botId, JSONObject args) {
    Result r = preview(capability, botId);
    if (botId > 0 && r.allowed()) {
      String why = BotAppAccess.accountDenial(db, kv, botId, capability, args);
      if (why != null) return new Result(Verdict.REFUSED, r.tier, why);
    }
    return r;
  }

  private Result globalPreview(String capability) {
    Policy.Tier t = tierFor(capability);
    if (t == Policy.Tier.NON_ROOT) return new Result(Verdict.SENT, t, "");
    if (t == Policy.Tier.BROWSER) {
      if (!Policy.tierSwitchOn(kv, Policy.Tier.BROWSER))
        return new Result(Verdict.REFUSED, t, "Victorious Browser actions are switched off in VictorBots. Turn on the Victorious Browser switch under More → Capability tiers first. Nothing was sent.");
      return new Result(Verdict.SENT, t, "");
    }
    if (t == Policy.Tier.ISLAND) {
      if (!Policy.tierSwitchOn(kv, Policy.Tier.ISLAND))
        return new Result(Verdict.REFUSED, t, "VictorLaunch Island app control is switched off in VictorBots. Turn on the VictorLaunch Island switch under More → Capability tiers first. Nothing was sent.");
      return new Result(Verdict.SENT, t, "");
    }
    if (t == null || !Policy.tierSwitchOn(kv, t))
      return new Result(Verdict.REFUSED, t, t == null
          ? "VictorBots does not recognise this capability as non-privileged, so it is not sent."
          : t.label + " actions are switched off in VictorBots. Nothing was sent.");
    Tiers.Status st = Tiers.load(kv).of(t, clock.getAsLong());
    if (st != Tiers.Status.AVAILABLE)
      return new Result(Verdict.UNAVAILABLE, t, t.label + " is " + st.label.toLowerCase(Locale.ROOT) + " according to DroidCommand. Nothing was sent.");
    if (t == Policy.Tier.SHIZUKU && (isSendablePrivileged(capability) || isChangingPrivileged(capability))) return new Result(Verdict.SENT, t, "");
    return new Result(Verdict.UNAVAILABLE, t, "This version of VictorBots only sends named " + t.label + " actions (read-only diagnostics and APK install); this action is not one of them. Nothing was sent.");
  }

  /** Decides, audits and (only for an allowed capability) sends one execute request. */
  public Result execute(Sender sender, String requestId, String capability, JSONObject args, String reason) throws Exception {
    return execute(sender, requestId, capability, args, reason, 0);
  }

  /** As above, for a job tied to a bot ({@code botId > 0}): the bot's per-bot app and task switches also apply. */
  public Result execute(Sender sender, String requestId, String capability, JSONObject args, String reason, long botId) throws Exception {
    Result r = preview(capability, botId, args);
    String tier = r.tier == null ? "unknown" : r.tier.id;
    String hash = AuditLog.argsHash(args);
    if (!r.allowed()) {
      audit.add(capability, hash, tier, r.verdict == Verdict.UNAVAILABLE ? AuditLog.UNAVAILABLE : AuditLog.REFUSED, "not sent", r.reason);
      return r;
    }
    String json;
    try {
      // A restricted bot's request passed the account check above. The account / profile keys are VictorBots' own
      // scope check and are not part of this version's capability contracts, which reject unknown keys, so they are
      // removed from the request that is validated and sent. Unrestricted requests are passed through unchanged.
      JSONObject outArgs = args;
      if (botId > 0 && BotAppAccess.isAppCapability(capability)
          && BotAppAccess.accountRestricted(kv, botId, BotAppAccess.appIdFor(capability)))
        outArgs = BotAppAccess.withoutAccountKeys(args);
      if (r.tier == Policy.Tier.BROWSER) BrowserExec.validateArgs(capability, outArgs);
      if (r.tier == Policy.Tier.ISLAND) IslandExec.validateArgs(capability, outArgs);
      if (r.tier == Policy.Tier.SHIZUKU) validateShizukuArgs(capability, outArgs);
      json = DcaExecCodec.execute(requestId, capability, outArgs, clock.getAsLong(), reason);
    } catch (IllegalArgumentException e) {
      audit.add(capability, hash, tier, AuditLog.REFUSED, "not sent", e.getMessage() == null ? "Invalid request." : e.getMessage());
      throw e;
    }
    audit.add(capability, hash, tier, AuditLog.SENT, "awaiting receipt", "");
    deliver(sender, json, capability, hash, tier);
    return r;
  }

  /** Asks DroidCommand for the receipt of an earlier request. Read-only. */
  public void receipt(Sender sender, String requestId, String capability) throws Exception {
    String json = DcaExecCodec.receipt(requestId);
    audit.add(capability, "", String.valueOf(tierOrUnknown(capability)), AuditLog.SENT, "receipt requested", "");
    deliver(sender, json, capability, "", String.valueOf(tierOrUnknown(capability)));
  }

  /** Asks DroidCommand what it offers and which tiers it reports. Read-only; sends no action. */
  public void discover(Sender sender, String requestId) throws Exception {
    String json = DcaExecCodec.discover(requestId);
    audit.add("discover", "", "non_root", AuditLog.DISCOVER, "requested", "");
    deliver(sender, json, "discover", "", "non_root");
  }

  /** Records what DroidCommand answered. Only outcome "executed" is ever shown as success. */
  public void recordReceipt(String capability, String outcome, String note) {
    audit.add(capability, "", String.valueOf(tierOrUnknown(capability)), AuditLog.RECEIPT, outcome, note);
  }

  /** Records the answer to a discover request and stores any tier / capability report. Never enables switches. */
  public void recordDiscover(DcaExecCodec.Reply reply) {
    Tiers.Report rep = Tiers.fromReply(reply, clock.getAsLong());
    if (rep != null) Tiers.store(kv, rep);
    // Remember which app capabilities DroidCommand listed, so per-bot App & task access can show them. Never enables anything.
    if (reply != null && reply.ok) BotAppAccess.recordDiscovered(kv, reply.capabilities);
    String outcome = rep == null ? "no usable reply"
        : reply.hasTiers ? "tiers reported"
        : !rep.browserCapabilities.isEmpty() ? rep.browserCapabilities.size() + " browser capabilities reported"
        : "no tier info";
    audit.add("discover", "", "non_root", AuditLog.DISCOVER, outcome, rep == null && reply != null ? reply.error : "");
  }

  private static String tierOrUnknown(String capability) {
    Policy.Tier t = tierFor(capability);
    return t == null ? "unknown" : t.id;
  }

  private void deliver(Sender sender, String json, String capability, String hash, String tier) throws Exception {
    try {
      sender.deliver(json);
    } catch (Exception e) {
      audit.add(capability, hash, tier, AuditLog.SEND_FAILED, "not sent", "DroidCommand's execution interface could not be opened.");
      throw e;
    }
  }
}
