package com.victorious.bots;

import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/**
 * Resource-aware job scheduling (roadmap: "Planned — resource-aware job scheduling").
 *
 * <p>Pure-Java decision engine (no {@code android.*} imports, no schema change). Before dispatch and
 * again immediately before starting, compares a job's declared model and memory needs against a
 * paired, owner-authorized device's recent capacity, thermal status, battery and charging state.
 *
 * <p>Invariants:
 * <ul>
 *   <li>Missing or stale measurements can NEVER authorize a new destination or allow dispatch.
 *   <li>Owner-selected devices, deadlines and existing approvals (including expiry) are strictly
 *       respected.
 *   <li>Jobs in {@link Jobs.State#UNKNOWN} or {@link Jobs.State#SUBMITTING} remain pending
 *       reconciliation so neither this phone nor a second phone can repeat the work.
 *   <li>Scheduling never grants shell access, never bypasses {@link ActionGate}, and never grants
 *       permission to send a message.
 * </ul>
 */
public final class ResourceScheduler {
  public static final long DEFAULT_MAX_AGE_MS = 5 * 60_000L;
  public static final long CLOCK_SKEW_MS = 30_000L;
  public static final int DEFAULT_MIN_BATTERY_PCT = 20;
  public static final int CRITICAL_BATTERY_PCT = 10;

  public static final long TELEMETRY_RETRY_MS = 60_000L;
  public static final long COOLDOWN_RETRY_MS = 2 * 60_000L;
  public static final long MEMORY_RETRY_MS = 2 * 60_000L;
  public static final long BATTERY_RETRY_MS = 5 * 60_000L;
  public static final long MODEL_RETRY_MS = 5 * 60_000L;

  private static final String KV_JOB_PREFIX = "rsched.job.";
  private static final String KV_DEV_PREFIX = "rsched.dev.";
  private static final String KV_DEC_PREFIX = "rsched.dec.";

  public enum ThermalState {
    NOMINAL("nominal"),
    LIGHT("light"),
    MODERATE("moderate"),
    SEVERE("severe (cooling down)"),
    CRITICAL("critical (cooling down)"),
    UNKNOWN("unknown");

    private final String label;

    ThermalState(String label) {
      this.label = label;
    }

    public String label() {
      return label;
    }

    public boolean isCoolingDown() {
      return this == SEVERE || this == CRITICAL;
    }

    public static ThermalState parse(String raw) {
      if (raw == null) return UNKNOWN;
      switch (raw.trim().toLowerCase(Locale.ROOT)) {
        case "nominal":
        case "none":
        case "ok":
          return NOMINAL;
        case "light":
          return LIGHT;
        case "moderate":
          return MODERATE;
        case "severe":
          return SEVERE;
        case "critical":
        case "emergency":
        case "shutdown":
          return CRITICAL;
        default:
          return UNKNOWN;
      }
    }
  }

  public enum Status {
    DISPATCH,
    WAIT,
    BLOCKED
  }

  public enum ReasonCode {
    READY,
    LOW_BATTERY,
    NOT_CHARGING,
    COOLING_DOWN,
    INSUFFICIENT_MEMORY,
    MODEL_UNAVAILABLE,
    MISSING_TELEMETRY,
    STALE_TELEMETRY,
    DEADLINE_EXPIRED,
    APPROVAL_EXPIRED,
    APPROVAL_MISSING,
    CANCELLED,
    PENDING_RECONCILIATION,
    ALREADY_ACTIVE_OR_DONE,
    OWNER_SELECTED_DEVICE_MISSING,
    DEVICE_NOT_AUTHORIZED,
    NO_ELIGIBLE_DEVICE
  }

  public static final class Reason {
    public final ReasonCode code;
    public final String deviceId;
    public final String message;

    public Reason(ReasonCode code, String deviceId, String message) {
      this.code = code;
      this.deviceId = deviceId == null ? "" : deviceId;
      this.message = message == null ? "" : message;
    }
  }

  /** Declared resource and scheduling requirements for a job. */
  public static final class JobRequirements {
    /** Optional model name the target device must report; empty means no model requirement. */
    public String model = "";
    /** Required available memory in MiB; 0 means no memory requirement. */
    public long memoryMb = 0;
    /** Epoch ms deadline after which the job must not be dispatched; 0 means no deadline. */
    public long deadlineAtMs = 0;
    /** Epoch ms when existing approval expires; 0 means no approval expiry set. */
    public long approvalExpiresAtMs = 0;
    /** Whether existing owner approval is present. */
    public boolean ownerApproved = true;
    /** Optional owner-selected device id. When set, only this device may be used. */
    public String selectedDeviceId = "";
    /** Minimum battery percentage on battery-powered devices (1..100). */
    public int minBatteryPct = DEFAULT_MIN_BATTERY_PCT;
    /** When true, battery-powered devices must be charging. */
    public boolean requireCharging = false;
    /** Explicit cancellation flag. */
    public boolean cancelled = false;

    public boolean hasDeclaredNeeds() {
      return !clean(model).isEmpty()
          || memoryMb > 0
          || deadlineAtMs > 0
          || !clean(selectedDeviceId).isEmpty()
          || requireCharging
          || minBatteryPct != DEFAULT_MIN_BATTERY_PCT;
    }

    public JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        if (!clean(model).isEmpty()) o.put("model", clean(model));
        if (memoryMb > 0) o.put("memory_mb", memoryMb);
        if (deadlineAtMs > 0) o.put("deadline_at_ms", deadlineAtMs);
        if (approvalExpiresAtMs > 0) o.put("approval_expires_at_ms", approvalExpiresAtMs);
        o.put("owner_approved", ownerApproved);
        if (!clean(selectedDeviceId).isEmpty()) o.put("selected_device_id", clean(selectedDeviceId));
        o.put("min_battery_pct", clampBattery(minBatteryPct));
        if (requireCharging) o.put("require_charging", true);
        if (cancelled) o.put("cancelled", true);
      } catch (JSONException ignored) {
      }
      return o;
    }

    public static JobRequirements fromJson(JSONObject o) {
      JobRequirements r = new JobRequirements();
      if (o == null) return r;
      r.model = clean(o.optString("model", ""));
      r.memoryMb = Math.max(0L, o.optLong("memory_mb", 0L));
      r.deadlineAtMs = Math.max(0L, o.optLong("deadline_at_ms", 0L));
      r.approvalExpiresAtMs = Math.max(0L, o.optLong("approval_expires_at_ms", 0L));
      r.ownerApproved = o.optBoolean("owner_approved", true);
      r.selectedDeviceId = clean(o.optString("selected_device_id", ""));
      r.minBatteryPct = clampBattery(o.optInt("min_battery_pct", DEFAULT_MIN_BATTERY_PCT));
      r.requireCharging = o.optBoolean("require_charging", false);
      r.cancelled = o.optBoolean("cancelled", false);
      return r;
    }
  }

  /** Recent resource telemetry snapshot for a paired device. Null fields mean missing/unknown. */
  public static final class DeviceCapacity {
    public String deviceId = "";
    public String label = "";
    public boolean paired = false;
    public boolean ownerAuthorized = false;
    public Long availableMemoryMb = null;
    public Long totalMemoryMb = null;
    public Set<String> models = null;
    public ThermalState thermal = ThermalState.UNKNOWN;
    public Integer batteryPct = null;
    public Boolean charging = null;
    /** True only when the device explicitly reports mains-only power (no battery, e.g. desktop PC). */
    public boolean onAcOnly = false;
    public long measuredAtMs = 0;
    public long maxAgeMs = DEFAULT_MAX_AGE_MS;
    /** Optional epoch ms when thermal cooldown ends. */
    public long cooldownUntilMs = 0;

    public String displayName() {
      return !clean(label).isEmpty() ? clean(label) : clean(deviceId);
    }

    public boolean isMissingTimestamp() {
      return measuredAtMs <= 0;
    }

    public boolean isFresh(long nowMs) {
      if (measuredAtMs <= 0) return false;
      if (measuredAtMs > nowMs + CLOCK_SKEW_MS) return false;
      long limit = maxAgeMs > 0 ? maxAgeMs : DEFAULT_MAX_AGE_MS;
      return (nowMs - measuredAtMs) <= limit;
    }

    public boolean isStale(long nowMs) {
      return measuredAtMs > 0 && !isFresh(nowMs);
    }

    public JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("device_id", clean(deviceId));
        o.put("label", clean(label));
        o.put("paired", paired);
        o.put("owner_authorized", ownerAuthorized);
        if (availableMemoryMb != null) o.put("available_memory_mb", availableMemoryMb.longValue());
        if (totalMemoryMb != null) o.put("total_memory_mb", totalMemoryMb.longValue());
        if (models != null) {
          JSONArray a = new JSONArray();
          List<String> sorted = new ArrayList<>(models);
          Collections.sort(sorted);
          for (String m : sorted) a.put(m);
          o.put("models", a);
        }
        o.put("thermal", thermal == null ? ThermalState.UNKNOWN.name() : thermal.name());
        if (batteryPct != null) o.put("battery_pct", batteryPct.intValue());
        if (charging != null) o.put("charging", charging.booleanValue());
        o.put("on_ac_only", onAcOnly);
        o.put("measured_at_ms", measuredAtMs);
        o.put("max_age_ms", maxAgeMs > 0 ? maxAgeMs : DEFAULT_MAX_AGE_MS);
        if (cooldownUntilMs > 0) o.put("cooldown_until_ms", cooldownUntilMs);
      } catch (JSONException ignored) {
      }
      return o;
    }

    public static DeviceCapacity fromJson(JSONObject o) {
      DeviceCapacity d = new DeviceCapacity();
      if (o == null) return d;
      d.deviceId = clean(o.optString("device_id", ""));
      d.label = clean(o.optString("label", ""));
      d.paired = o.optBoolean("paired", false);
      d.ownerAuthorized = o.optBoolean("owner_authorized", false);
      if (o.has("available_memory_mb") && !o.isNull("available_memory_mb"))
        d.availableMemoryMb = o.optLong("available_memory_mb");
      if (o.has("total_memory_mb") && !o.isNull("total_memory_mb"))
        d.totalMemoryMb = o.optLong("total_memory_mb");
      JSONArray ma = o.optJSONArray("models");
      if (ma != null) {
        d.models = new LinkedHashSet<>();
        for (int i = 0; i < ma.length(); i++) {
          String s = clean(ma.optString(i, ""));
          if (!s.isEmpty()) d.models.add(s);
        }
      }
      d.thermal = ThermalState.parse(o.optString("thermal", "unknown"));
      if (o.has("battery_pct") && !o.isNull("battery_pct"))
        d.batteryPct = o.optInt("battery_pct");
      if (o.has("charging") && !o.isNull("charging"))
        d.charging = o.optBoolean("charging");
      d.onAcOnly = o.optBoolean("on_ac_only", false);
      d.measuredAtMs = o.optLong("measured_at_ms", 0L);
      d.maxAgeMs = o.optLong("max_age_ms", DEFAULT_MAX_AGE_MS);
      d.cooldownUntilMs = o.optLong("cooldown_until_ms", 0L);
      return d;
    }
  }

  /** Scheduling decision with human-readable explanation and reconsideration time. */
  public static final class Decision {
    public final Status status;
    public final String selectedDeviceId;
    public final String selectedDeviceLabel;
    public final long reconsiderAtMs;
    public final List<Reason> reasons;
    public final String summary;

    Decision(Status status, String deviceId, String deviceLabel, long reconsiderAtMs, List<Reason> reasons, String summary) {
      this.status = status;
      this.selectedDeviceId = deviceId == null ? "" : deviceId;
      this.selectedDeviceLabel = deviceLabel == null ? "" : deviceLabel;
      this.reconsiderAtMs = Math.max(0L, reconsiderAtMs);
      this.reasons = Collections.unmodifiableList(new ArrayList<>(reasons));
      this.summary = summary == null ? "" : summary;
    }

    public boolean canDispatch() {
      return status == Status.DISPATCH;
    }

    public boolean isWaiting() {
      return status == Status.WAIT;
    }

    public boolean isBlocked() {
      return status == Status.BLOCKED;
    }

    public boolean hasReason(ReasonCode code) {
      for (Reason r : reasons) if (r.code == code) return true;
      return false;
    }

    /** Scheduling is strictly a narrowing gate; it never grants shell access or message sending. */
    public boolean grantsShellOrMessaging() {
      return false;
    }
  }

  // ------------------------------------------------------------------ core evaluation

  /** Pre-dispatch evaluation without an external reconciliation set. */
  public static Decision evaluate(Jobs.Job job, JobRequirements req, List<DeviceCapacity> devices, long nowMs) {
    return evaluate(job, req, devices, null, nowMs);
  }

  /**
   * Evaluates whether {@code job} may be dispatched now, must wait (with reasons and reconsideration
   * time), or is blocked. Never modifies job state and never opens a network connection.
   */
  public static Decision evaluate(
      Jobs.Job job,
      JobRequirements req,
      List<DeviceCapacity> devices,
      Set<String> pendingReconciliationRequestIds,
      long nowMs) {
    JobRequirements r = req == null ? new JobRequirements() : req;

    // 1. Job lifecycle, cancellation, pending reconciliation, approval & deadline checks.
    Decision gate = checkJobGates(job, r, pendingReconciliationRequestIds, nowMs);
    if (gate != null) return gate;

    List<DeviceCapacity> pool = devices == null ? Collections.<DeviceCapacity>emptyList() : devices;
    String pinned = clean(r.selectedDeviceId);

    // 2. Owner-selected device: strictly respected; never silently rerouted to another device.
    if (!pinned.isEmpty()) {
      DeviceCapacity chosen = null;
      for (DeviceCapacity d : pool) {
        if (d != null && pinned.equals(clean(d.deviceId))) {
          chosen = d;
          break;
        }
      }
      if (chosen == null) {
        return blocked(
            ReasonCode.OWNER_SELECTED_DEVICE_MISSING,
            pinned,
            "Owner-selected device “" + pinned + "” is not paired or not available. Scheduling will not switch to another device.");
      }
      if (!chosen.paired || !chosen.ownerAuthorized) {
        return blocked(
            ReasonCode.DEVICE_NOT_AUTHORIZED,
            chosen.deviceId,
            "Owner-selected device “" + chosen.displayName() + "” is not paired and owner-authorized. Missing or stale measurements cannot authorize a new destination.");
      }
      DeviceEval ev = checkDevice(chosen, r, nowMs);
      if (ev.eligible) {
        return dispatch(chosen);
      }
      return waitDecision(ev.reasons, capReconsider(ev.reconsiderAtMs, r, nowMs));
    }

    // 3. No single device pinned: evaluate only already paired, owner-authorized devices.
    List<DeviceCapacity> authorized = new ArrayList<>();
    for (DeviceCapacity d : pool) {
      if (d != null && d.paired && d.ownerAuthorized && !clean(d.deviceId).isEmpty()) {
        authorized.add(d);
      }
    }
    if (authorized.isEmpty()) {
      return blocked(
          ReasonCode.DEVICE_NOT_AUTHORIZED,
          "",
          "No paired, owner-authorized device is available. Missing or stale measurements cannot authorize a new destination.");
    }

    List<DeviceCapacity> eligible = new ArrayList<>();
    List<Reason> allWaitReasons = new ArrayList<>();
    long earliestReconsider = Long.MAX_VALUE;

    for (DeviceCapacity d : authorized) {
      DeviceEval ev = checkDevice(d, r, nowMs);
      if (ev.eligible) {
        eligible.add(d);
      } else {
        allWaitReasons.addAll(ev.reasons);
        if (ev.reconsiderAtMs > 0 && ev.reconsiderAtMs < earliestReconsider) {
          earliestReconsider = ev.reconsiderAtMs;
        }
      }
    }

    if (!eligible.isEmpty()) {
      DeviceCapacity best = pickBest(eligible);
      return dispatch(best);
    }

    long reconsider = earliestReconsider == Long.MAX_VALUE ? nowMs + TELEMETRY_RETRY_MS : earliestReconsider;
    return waitDecision(allWaitReasons, capReconsider(reconsider, r, nowMs));
  }

  /**
   * Rechecks eligibility immediately before starting a job on {@code target}. Catches late low
   * battery, cooling down, stale telemetry, expired approval, deadline expiry, cancellation, or
   * disconnect/unknown state that occurred since the earlier preview.
   */
  public static Decision recheckBeforeStart(
      Jobs.Job job,
      JobRequirements req,
      DeviceCapacity target,
      long nowMs) {
    return recheckBeforeStart(job, req, target, null, nowMs);
  }

  public static Decision recheckBeforeStart(
      Jobs.Job job,
      JobRequirements req,
      DeviceCapacity target,
      Set<String> pendingReconciliationRequestIds,
      long nowMs) {
    JobRequirements r = req == null ? new JobRequirements() : req;
    Decision gate = checkJobGates(job, r, pendingReconciliationRequestIds, nowMs);
    if (gate != null) return gate;

    if (target == null || clean(target.deviceId).isEmpty()) {
      return blocked(
          ReasonCode.OWNER_SELECTED_DEVICE_MISSING,
          "",
          "Target device is no longer available before start. Job was not started.");
    }
    String pinned = clean(r.selectedDeviceId);
    if (!pinned.isEmpty() && !pinned.equals(clean(target.deviceId))) {
      return blocked(
          ReasonCode.OWNER_SELECTED_DEVICE_MISSING,
          target.deviceId,
          "Target device “" + target.displayName() + "” does not match owner-selected device “" + pinned + "”. Job was not started.");
    }
    if (!target.paired || !target.ownerAuthorized) {
      return blocked(
          ReasonCode.DEVICE_NOT_AUTHORIZED,
          target.deviceId,
          "Device “" + target.displayName() + "” is not paired and owner-authorized. Missing or stale measurements cannot authorize a new destination.");
    }
    DeviceEval ev = checkDevice(target, r, nowMs);
    if (ev.eligible) return dispatch(target);
    return waitDecision(ev.reasons, capReconsider(ev.reconsiderAtMs, r, nowMs));
  }

  /** True when the job's outcome is unknown and must remain pending reconciliation. */
  public static boolean isPendingReconciliation(Jobs.Job job) {
    return job != null && (job.state == Jobs.State.UNKNOWN || job.state == Jobs.State.SUBMITTING);
  }

  /**
   * True only when a second phone/device would be allowed to dispatch this job. Returns false for
   * {@link Jobs.State#UNKNOWN} and {@link Jobs.State#SUBMITTING} (pending reconciliation), as well
   * as any active, terminal or unapproved proposal state.
   */
  public static boolean canSecondDeviceRun(Jobs.Job job) {
    return job != null && job.state == Jobs.State.DRAFT;
  }

  // ------------------------------------------------------------------ runner telemetry parser

  /**
   * Defensively parses the optional {@code resources} object from a PC runner's {@code /capabilities}
   * response. Missing fields stay null/unknown; never invents capacity or authorizes a device.
   */
  public static DeviceCapacity parseRunnerResources(
      String deviceId,
      String label,
      JSONObject capabilitiesJson,
      boolean ownerAuthorized,
      long fallbackNowMs) {
    DeviceCapacity d = new DeviceCapacity();
    d.deviceId = clean(deviceId);
    d.label = clean(label);
    d.paired = capabilitiesJson != null;
    d.ownerAuthorized = ownerAuthorized;
    if (capabilitiesJson == null) return d;

    JSONObject res = capabilitiesJson.optJSONObject("resources");
    if (res == null) {
      // Runner did not report resources -> leave measuredAtMs = 0 (missing telemetry).
      return d;
    }
    if (res.has("memory_available_mb") && !res.isNull("memory_available_mb")) {
      long v = res.optLong("memory_available_mb", -1L);
      if (v >= 0) d.availableMemoryMb = v;
    }
    if (res.has("memory_total_mb") && !res.isNull("memory_total_mb")) {
      long v = res.optLong("memory_total_mb", -1L);
      if (v >= 0) d.totalMemoryMb = v;
    }
    if (res.has("thermal") && !res.isNull("thermal")) {
      d.thermal = ThermalState.parse(res.optString("thermal", "unknown"));
    }
    if (res.has("battery_pct") && !res.isNull("battery_pct")) {
      int b = res.optInt("battery_pct", -1);
      if (b >= 0 && b <= 100) d.batteryPct = b;
    }
    if (res.has("charging") && !res.isNull("charging")) {
      d.charging = res.optBoolean("charging");
    }
    d.onAcOnly = res.optBoolean("on_ac_only", false);
    if (res.has("models") && !res.isNull("models")) {
      JSONArray ma = res.optJSONArray("models");
      if (ma != null) {
        d.models = new LinkedHashSet<>();
        for (int i = 0; i < ma.length(); i++) {
          String m = clean(ma.optString(i, ""));
          if (!m.isEmpty()) d.models.add(m);
        }
      }
    }
    if (res.has("measured_at") && !res.isNull("measured_at")) {
      double sec = res.optDouble("measured_at", 0.0);
      if (sec > 0.0) {
        // Runner reports epoch seconds; convert to ms.
        d.measuredAtMs = sec > 1e11 ? (long) sec : (long) (sec * 1000.0);
      }
    } else if (fallbackNowMs > 0) {
      d.measuredAtMs = fallbackNowMs;
    }
    if (res.has("cooldown_until_ms") && !res.isNull("cooldown_until_ms")) {
      d.cooldownUntilMs = Math.max(0L, res.optLong("cooldown_until_ms", 0L));
    }
    return d;
  }

  // ------------------------------------------------------------------ KV persistence (schema stays v13)

  public static void saveJobRequirements(KV kv, long jobId, JobRequirements req) {
    if (kv == null || jobId <= 0) return;
    if (req == null) kv.put(KV_JOB_PREFIX + jobId, "");
    else kv.put(KV_JOB_PREFIX + jobId, req.toJson().toString());
  }

  public static JobRequirements loadJobRequirements(KV kv, long jobId) {
    if (kv == null || jobId <= 0) return new JobRequirements();
    String raw = kv.get(KV_JOB_PREFIX + jobId, "");
    if (raw == null || raw.isEmpty()) return new JobRequirements();
    try {
      return JobRequirements.fromJson(new JSONObject(raw));
    } catch (JSONException e) {
      return new JobRequirements();
    }
  }

  public static void clearJobRequirements(KV kv, long jobId) {
    if (kv == null || jobId <= 0) return;
    kv.put(KV_JOB_PREFIX + jobId, "");
    kv.put(KV_DEC_PREFIX + jobId, "");
  }

  public static void saveDeviceSnapshot(KV kv, DeviceCapacity cap) {
    if (kv == null || cap == null || clean(cap.deviceId).isEmpty()) return;
    kv.put(KV_DEV_PREFIX + clean(cap.deviceId), cap.toJson().toString());
  }

  public static DeviceCapacity loadDeviceSnapshot(KV kv, String deviceId) {
    if (kv == null || clean(deviceId).isEmpty()) return null;
    String raw = kv.get(KV_DEV_PREFIX + clean(deviceId), "");
    if (raw == null || raw.isEmpty()) return null;
    try {
      return DeviceCapacity.fromJson(new JSONObject(raw));
    } catch (JSONException e) {
      return null;
    }
  }

  public static void clearDeviceSnapshot(KV kv, String deviceId) {
    if (kv == null || clean(deviceId).isEmpty()) return;
    kv.put(KV_DEV_PREFIX + clean(deviceId), "");
  }

  public static void saveLastDecision(KV kv, long jobId, Decision d, long atMs) {
    if (kv == null || jobId <= 0 || d == null) return;
    try {
      JSONObject o = new JSONObject();
      o.put("status", d.status.name());
      o.put("summary", d.summary);
      o.put("reconsider_at_ms", d.reconsiderAtMs);
      o.put("at_ms", atMs);
      kv.put(KV_DEC_PREFIX + jobId, o.toString());
    } catch (JSONException ignored) {
    }
  }

  public static String loadLastDecisionSummary(KV kv, long jobId) {
    if (kv == null || jobId <= 0) return "";
    String raw = kv.get(KV_DEC_PREFIX + jobId, "");
    if (raw == null || raw.isEmpty()) return "";
    try {
      return new JSONObject(raw).optString("summary", "");
    } catch (JSONException e) {
      return "";
    }
  }

  public static String formatTime(long epochMs) {
    if (epochMs <= 0) return "when updated";
    return new SimpleDateFormat("MMM d HH:mm:ss", Locale.ROOT).format(new Date(epochMs));
  }

  // ------------------------------------------------------------------ internals

  private static Decision checkJobGates(
      Jobs.Job job,
      JobRequirements r,
      Set<String> pendingReconciliationRequestIds,
      long nowMs) {
    if (job == null) {
      return blocked(ReasonCode.NO_ELIGIBLE_DEVICE, "", "Job no longer exists.");
    }
    if (r.cancelled || job.state == Jobs.State.CANCELLED) {
      return blocked(ReasonCode.CANCELLED, "", "Job was cancelled and will not be dispatched.");
    }
    if (isPendingReconciliation(job)
        || (pendingReconciliationRequestIds != null
            && job.requestId != null
            && !job.requestId.isEmpty()
            && pendingReconciliationRequestIds.contains(job.requestId))) {
      return blocked(
          ReasonCode.PENDING_RECONCILIATION,
          "",
          "Outcome is unknown and pending reconciliation with the backend. Do not repeat this job on this or another device until reconciled.");
    }
    if (job.state == Jobs.State.PROPOSED) {
      return blocked(
          ReasonCode.APPROVAL_MISSING,
          "",
          "This job is a bot proposal. Owner approval is required before scheduling.");
    }
    if (job.state != Jobs.State.DRAFT) {
      return blocked(
          ReasonCode.ALREADY_ACTIVE_OR_DONE,
          "",
          "Job is already " + job.state.label + " and cannot be dispatched again.");
    }
    if (!r.ownerApproved) {
      return blocked(
          ReasonCode.APPROVAL_MISSING,
          "",
          "Existing owner approval is missing. Scheduling never approves a job on your behalf.");
    }
    if (r.approvalExpiresAtMs > 0 && nowMs >= r.approvalExpiresAtMs) {
      return blocked(
          ReasonCode.APPROVAL_EXPIRED,
          "",
          "Existing approval expired at " + formatTime(r.approvalExpiresAtMs) + ". Renew approval before dispatching.");
    }
    if (r.deadlineAtMs > 0 && nowMs >= r.deadlineAtMs) {
      return blocked(
          ReasonCode.DEADLINE_EXPIRED,
          "",
          "Job deadline passed at " + formatTime(r.deadlineAtMs) + ". It will not be dispatched.");
    }
    return null;
  }

  private static final class DeviceEval {
    boolean eligible;
    List<Reason> reasons = new ArrayList<>();
    long reconsiderAtMs = 0;

    void add(ReasonCode code, String deviceId, String msg, long retryAt) {
      reasons.add(new Reason(code, deviceId, msg));
      if (retryAt > 0 && (reconsiderAtMs == 0 || retryAt > reconsiderAtMs)) {
        reconsiderAtMs = retryAt;
      }
    }
  }

  private static DeviceEval checkDevice(DeviceCapacity d, JobRequirements r, long nowMs) {
    DeviceEval ev = new DeviceEval();
    String name = d.displayName();
    String did = clean(d.deviceId);

    // 1. Measurement freshness
    if (d.isMissingTimestamp()) {
      ev.add(
          ReasonCode.MISSING_TELEMETRY,
          did,
          "No recent capacity measurement from " + name + ". Missing measurements cannot authorize dispatch.",
          nowMs + TELEMETRY_RETRY_MS);
      ev.eligible = false;
      return ev;
    }
    if (d.isStale(nowMs)) {
      ev.add(
          ReasonCode.STALE_TELEMETRY,
          did,
          "Capacity measurement from " + name + " is stale (recorded " + formatTime(d.measuredAtMs) + "). Waiting for a fresh reading.",
          nowMs + TELEMETRY_RETRY_MS);
      ev.eligible = false;
      return ev;
    }

    // 2. Thermal status
    ThermalState th = d.thermal == null ? ThermalState.UNKNOWN : d.thermal;
    if (th == ThermalState.UNKNOWN) {
      ev.add(
          ReasonCode.MISSING_TELEMETRY,
          did,
          "Thermal status is unknown for " + name + ".",
          nowMs + TELEMETRY_RETRY_MS);
    } else if (th.isCoolingDown()) {
      long retryAt = d.cooldownUntilMs > nowMs ? d.cooldownUntilMs : nowMs + COOLDOWN_RETRY_MS;
      ev.add(
          ReasonCode.COOLING_DOWN,
          did,
          name + " is cooling down (thermal: " + th.label() + ").",
          retryAt);
    }

    // 3. Battery & charging state (for battery-powered devices)
    if (!d.onAcOnly) {
      if (d.batteryPct == null || d.charging == null) {
        ev.add(
            ReasonCode.MISSING_TELEMETRY,
            did,
            "Battery or charging state is unknown for " + name + ".",
            nowMs + TELEMETRY_RETRY_MS);
      } else {
        int pct = d.batteryPct.intValue();
        boolean chg = Boolean.TRUE.equals(d.charging);
        int minBat = clampBattery(r.minBatteryPct);
        if (r.requireCharging && !chg) {
          ev.add(
              ReasonCode.NOT_CHARGING,
              did,
              name + " is not charging (charging is required for this job).",
              nowMs + BATTERY_RETRY_MS);
        }
        if (pct < CRITICAL_BATTERY_PCT) {
          ev.add(
              ReasonCode.LOW_BATTERY,
              did,
              name + " battery is critically low (" + pct + "%).",
              nowMs + BATTERY_RETRY_MS);
        } else if (pct < minBat && !chg) {
          ev.add(
              ReasonCode.LOW_BATTERY,
              did,
              name + " battery is low (" + pct + "%, need at least " + minBat + "% or charging).",
              nowMs + BATTERY_RETRY_MS);
        }
      }
    }

    // 4. Memory need
    if (r.memoryMb > 0) {
      if (d.availableMemoryMb == null) {
        ev.add(
            ReasonCode.MISSING_TELEMETRY,
            did,
            "Available memory is unknown for " + name + " (job needs " + r.memoryMb + " MiB).",
            nowMs + TELEMETRY_RETRY_MS);
      } else if (d.availableMemoryMb.longValue() < r.memoryMb) {
        ev.add(
            ReasonCode.INSUFFICIENT_MEMORY,
            did,
            name + " has " + d.availableMemoryMb + " MiB available, but job needs " + r.memoryMb + " MiB.",
            nowMs + MEMORY_RETRY_MS);
      }
    }

    // 5. Declared model need
    String needModel = clean(r.model);
    if (!needModel.isEmpty()) {
      if (d.models == null) {
        ev.add(
            ReasonCode.MISSING_TELEMETRY,
            did,
            "Available models are unknown for " + name + " (job needs model “" + needModel + "”).",
            nowMs + TELEMETRY_RETRY_MS);
      } else if (!hasModel(d.models, needModel)) {
        ev.add(
            ReasonCode.MODEL_UNAVAILABLE,
            did,
            name + " does not report required model “" + needModel + "”.",
            nowMs + MODEL_RETRY_MS);
      }
    }

    ev.eligible = ev.reasons.isEmpty();
    return ev;
  }

  private static boolean hasModel(Set<String> available, String needed) {
    for (String m : available) {
      if (m != null && m.trim().equalsIgnoreCase(needed)) return true;
    }
    return false;
  }

  private static DeviceCapacity pickBest(List<DeviceCapacity> eligible) {
    DeviceCapacity best = eligible.get(0);
    for (int i = 1; i < eligible.size(); i++) {
      DeviceCapacity cand = eligible.get(i);
      if (compareDevice(cand, best) > 0) best = cand;
    }
    return best;
  }

  /** Higher score = better fit among already-eligible, paired, owner-authorized devices. */
  private static int compareDevice(DeviceCapacity a, DeviceCapacity b) {
    int powerA = a.onAcOnly ? 2 : (Boolean.TRUE.equals(a.charging) ? 1 : 0);
    int powerB = b.onAcOnly ? 2 : (Boolean.TRUE.equals(b.charging) ? 1 : 0);
    if (powerA != powerB) return Integer.compare(powerA, powerB);

    int thA = thermalRank(a.thermal);
    int thB = thermalRank(b.thermal);
    if (thA != thB) return Integer.compare(thA, thB);

    long memA = a.availableMemoryMb == null ? -1L : a.availableMemoryMb.longValue();
    long memB = b.availableMemoryMb == null ? -1L : b.availableMemoryMb.longValue();
    if (memA != memB) return Long.compare(memA, memB);

    return clean(b.deviceId).compareTo(clean(a.deviceId));
  }

  private static int thermalRank(ThermalState t) {
    if (t == null) return 0;
    switch (t) {
      case NOMINAL: return 3;
      case LIGHT: return 2;
      case MODERATE: return 1;
      default: return 0;
    }
  }

  private static long capReconsider(long reconsiderAtMs, JobRequirements r, long nowMs) {
    long out = reconsiderAtMs > nowMs ? reconsiderAtMs : nowMs + TELEMETRY_RETRY_MS;
    if (r.deadlineAtMs > 0 && out > r.deadlineAtMs) out = r.deadlineAtMs;
    if (r.approvalExpiresAtMs > 0 && out > r.approvalExpiresAtMs) out = r.approvalExpiresAtMs;
    return out;
  }

  private static Decision dispatch(DeviceCapacity d) {
    Reason ok = new Reason(ReasonCode.READY, d.deviceId, "Ready to dispatch to " + d.displayName() + ".");
    return new Decision(Status.DISPATCH, d.deviceId, d.displayName(), 0L, Collections.singletonList(ok), ok.message);
  }

  private static Decision waitDecision(List<Reason> reasons, long reconsiderAtMs) {
    StringBuilder sb = new StringBuilder("Waiting: ");
    for (int i = 0; i < reasons.size(); i++) {
      if (i > 0) sb.append(" ");
      sb.append(reasons.get(i).message);
    }
    if (reconsiderAtMs > 0) {
      sb.append(" Reconsider at ").append(formatTime(reconsiderAtMs)).append(".");
    }
    return new Decision(Status.WAIT, "", "", reconsiderAtMs, reasons, sb.toString());
  }

  private static Decision blocked(ReasonCode code, String deviceId, String message) {
    Reason r = new Reason(code, deviceId, message);
    return new Decision(Status.BLOCKED, "", "", 0L, Collections.singletonList(r), message);
  }

  private static int clampBattery(int pct) {
    return Math.max(1, Math.min(100, pct));
  }

  private static String clean(String s) {
    return s == null ? "" : s.trim();
  }

  private ResourceScheduler() {}
}
