import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/**
 * Tests resource-aware job scheduling: model & memory matching, low battery, charging, cooling down,
 * missing/stale measurements, owner-selected devices, deadlines, expired approvals, cancellation,
 * pre-start eligibility recheck, disconnect after dispatch + pending reconciliation (preventing a
 * second phone from repeating work), and never granting shell or message-sending access.
 */
public final class ResourceSchedulerTest {
  private static final long NOW = 1_760_000_000_000L;

  private static Jobs.Job draftJob(String requestId) {
    Jobs.Job j = new Jobs.Job();
    j.id = 1;
    j.requestId = requestId;
    j.title = "Test job";
    j.backend = "PC";
    j.tool = "cmd.build";
    j.state = Jobs.State.DRAFT;
    j.stateSource = "local";
    return j;
  }

  private static ResourceScheduler.DeviceCapacity healthyPhone(String id, String label, long memMb, String... models) {
    ResourceScheduler.DeviceCapacity d = new ResourceScheduler.DeviceCapacity();
    d.deviceId = id;
    d.label = label;
    d.paired = true;
    d.ownerAuthorized = true;
    d.availableMemoryMb = memMb;
    d.totalMemoryMb = memMb * 2;
    d.models = new LinkedHashSet<>(Arrays.asList(models));
    d.thermal = ResourceScheduler.ThermalState.NOMINAL;
    d.batteryPct = 80;
    d.charging = false;
    d.onAcOnly = false;
    d.measuredAtMs = NOW - 10_000L;
    return d;
  }

  private static ResourceScheduler.DeviceCapacity healthyDesktop(String id, String label, long memMb, String... models) {
    ResourceScheduler.DeviceCapacity d = new ResourceScheduler.DeviceCapacity();
    d.deviceId = id;
    d.label = label;
    d.paired = true;
    d.ownerAuthorized = true;
    d.availableMemoryMb = memMb;
    d.totalMemoryMb = memMb * 2;
    d.models = new LinkedHashSet<>(Arrays.asList(models));
    d.thermal = ResourceScheduler.ThermalState.NOMINAL;
    d.onAcOnly = true;
    d.measuredAtMs = NOW - 15_000L;
    return d;
  }

  public static void main(String[] args) throws Exception {
    testModelAndMemoryMatching();
    testLowBatteryAndCharging();
    testCoolingDown();
    testMissingAndStaleCannotAuthorizeNewDestination();
    testOwnerSelectedDevice();
    testDeadlinesAndApprovals();
    testCancellation();
    testRecheckBeforeStart();
    testDisconnectAfterDispatchAndSecondPhoneReconciliation();
    testRunnerResourcesParserAndKvPersistence();
    testNeverGrantsShellOrMessaging();
    T.done();
  }

  private static void testModelAndMemoryMatching() {
    Jobs.Job j = draftJob("req-model-1");
    ResourceScheduler.JobRequirements req = new ResourceScheduler.JobRequirements();
    req.model = "llama3.2:8b";
    req.memoryMb = 6144;

    ResourceScheduler.DeviceCapacity pc = healthyDesktop("pc:1", "Ubuntu PC", 12288, "LLAMA3.2:8B", "qwen2.5:7b");
    ResourceScheduler.Decision ok = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("matching model & sufficient memory dispatches", ok.canDispatch());
    T.eq("selected device is pc:1", "pc:1", ok.selectedDeviceId);
    T.check("never grants shell or messaging", !ok.grantsShellOrMessaging());

    // Insufficient memory -> WAIT with reason & reconsider time
    pc.availableMemoryMb = 4096L;
    ResourceScheduler.Decision lowMem = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("insufficient memory waits", lowMem.isWaiting());
    T.check("wait reason is INSUFFICIENT_MEMORY", lowMem.hasReason(ResourceScheduler.ReasonCode.INSUFFICIENT_MEMORY));
    T.check("wait has reconsideration time in future", lowMem.reconsiderAtMs > NOW);
    T.check("summary explains why and when reconsidered", lowMem.summary.contains("4096") && lowMem.summary.contains("Reconsider at"));

    // Model unavailable -> WAIT
    pc.availableMemoryMb = 12288L;
    pc.models = new LinkedHashSet<>(Collections.singletonList("qwen2.5:7b"));
    ResourceScheduler.Decision noModel = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("missing model waits", noModel.isWaiting());
    T.check("wait reason is MODEL_UNAVAILABLE", noModel.hasReason(ResourceScheduler.ReasonCode.MODEL_UNAVAILABLE));
    T.check("model wait has reconsideration time", noModel.reconsiderAtMs > NOW);

    // Unknown memory / models (null) -> WAIT with MISSING_TELEMETRY
    pc.availableMemoryMb = null;
    pc.models = null;
    ResourceScheduler.Decision unk = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("null memory & models wait", unk.isWaiting());
    T.check("wait reason is MISSING_TELEMETRY", unk.hasReason(ResourceScheduler.ReasonCode.MISSING_TELEMETRY));
  }

  private static void testLowBatteryAndCharging() {
    Jobs.Job j = draftJob("req-bat-1");
    ResourceScheduler.JobRequirements req = new ResourceScheduler.JobRequirements();
    req.minBatteryPct = 25;

    ResourceScheduler.DeviceCapacity phone = healthyPhone("phone:1", "Moto G", 4096, "phi3");
    phone.batteryPct = 18;
    phone.charging = false;

    ResourceScheduler.Decision low = ResourceScheduler.evaluate(j, req, Collections.singletonList(phone), NOW);
    T.check("low battery not charging waits", low.isWaiting());
    T.check("low battery reason recorded", low.hasReason(ResourceScheduler.ReasonCode.LOW_BATTERY));
    T.check("low battery has reconsideration time", low.reconsiderAtMs > NOW);

    // Same 18% while charging -> allowed (above critical 10%)
    phone.charging = true;
    ResourceScheduler.Decision chgOk = ResourceScheduler.evaluate(j, req, Collections.singletonList(phone), NOW);
    T.check("18% while charging dispatches", chgOk.canDispatch());

    // Critically low (7%) even while charging -> still waits
    phone.batteryPct = 7;
    ResourceScheduler.Decision crit = ResourceScheduler.evaluate(j, req, Collections.singletonList(phone), NOW);
    T.check("critically low battery waits even when charging", crit.isWaiting());
    T.check("critically low reason is LOW_BATTERY", crit.hasReason(ResourceScheduler.ReasonCode.LOW_BATTERY));

    // requireCharging = true with 85% not charging -> waits NOT_CHARGING
    req.requireCharging = true;
    phone.batteryPct = 85;
    phone.charging = false;
    ResourceScheduler.Decision notChg = ResourceScheduler.evaluate(j, req, Collections.singletonList(phone), NOW);
    T.check("requireCharging blocks discharging phone", notChg.isWaiting());
    T.check("reason is NOT_CHARGING", notChg.hasReason(ResourceScheduler.ReasonCode.NOT_CHARGING));

    // AC-only desktop PC passes even when batteryPct/charging are null
    ResourceScheduler.DeviceCapacity pc = healthyDesktop("pc:ac", "Desktop PC", 16384);
    ResourceScheduler.Decision pcOk = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("AC-only desktop passes requireCharging without battery sensor", pcOk.canDispatch());
  }

  private static void testCoolingDown() {
    Jobs.Job j = draftJob("req-cool-1");
    ResourceScheduler.JobRequirements req = new ResourceScheduler.JobRequirements();

    ResourceScheduler.DeviceCapacity phone = healthyPhone("phone:hot", "Nexus 6P", 2048);
    phone.thermal = ResourceScheduler.ThermalState.SEVERE;
    phone.cooldownUntilMs = NOW + 180_000L;

    ResourceScheduler.Decision hot = ResourceScheduler.evaluate(j, req, Collections.singletonList(phone), NOW);
    T.check("severe thermal waits (cooling down)", hot.isWaiting());
    T.check("reason is COOLING_DOWN", hot.hasReason(ResourceScheduler.ReasonCode.COOLING_DOWN));
    T.eq("reconsider uses explicit cooldownUntilMs", NOW + 180_000L, hot.reconsiderAtMs);
    T.check("summary mentions cooling down", hot.summary.toLowerCase(Locale.ROOT).contains("cooling down"));

    phone.thermal = ResourceScheduler.ThermalState.CRITICAL;
    phone.cooldownUntilMs = 0;
    ResourceScheduler.Decision crit = ResourceScheduler.evaluate(j, req, Collections.singletonList(phone), NOW);
    T.check("critical thermal waits", crit.isWaiting());
    T.eq("default cooldown retry used", NOW + ResourceScheduler.COOLDOWN_RETRY_MS, crit.reconsiderAtMs);

    phone.thermal = ResourceScheduler.ThermalState.MODERATE;
    T.check("moderate thermal is eligible", ResourceScheduler.evaluate(j, req, Collections.singletonList(phone), NOW).canDispatch());

    phone.thermal = ResourceScheduler.ThermalState.UNKNOWN;
    ResourceScheduler.Decision unkTh = ResourceScheduler.evaluate(j, req, Collections.singletonList(phone), NOW);
    T.check("unknown thermal waits for telemetry", unkTh.isWaiting());
    T.check("unknown thermal reason is MISSING_TELEMETRY", unkTh.hasReason(ResourceScheduler.ReasonCode.MISSING_TELEMETRY));
  }

  private static void testMissingAndStaleCannotAuthorizeNewDestination() {
    Jobs.Job j = draftJob("req-stale-1");
    ResourceScheduler.JobRequirements req = new ResourceScheduler.JobRequirements();

    // Authorized device has stale measurements; unauthorized device is fresh and huge.
    ResourceScheduler.DeviceCapacity staleAuth = healthyDesktop("pc:auth", "My PC", 16384);
    staleAuth.measuredAtMs = NOW - (ResourceScheduler.DEFAULT_MAX_AGE_MS + 10_000L);

    ResourceScheduler.DeviceCapacity freshUnauth = healthyDesktop("pc:rogue", "Unauthorized PC", 65536);
    freshUnauth.ownerAuthorized = false;

    ResourceScheduler.DeviceCapacity freshUnpaired = healthyDesktop("pc:unpaired", "Unpaired PC", 65536);
    freshUnpaired.paired = false;

    ResourceScheduler.Decision d = ResourceScheduler.evaluate(j, req, Arrays.asList(staleAuth, freshUnauth, freshUnpaired), NOW);
    T.check("stale authorized device waits instead of using unauthorized device", d.isWaiting());
    T.check("reason is STALE_TELEMETRY", d.hasReason(ResourceScheduler.ReasonCode.STALE_TELEMETRY));
    T.eq("no unauthorized destination selected", "", d.selectedDeviceId);

    // Missing timestamp on authorized device -> WAIT, never authorizes unauthorized device
    staleAuth.measuredAtMs = 0;
    ResourceScheduler.Decision dMiss = ResourceScheduler.evaluate(j, req, Arrays.asList(staleAuth, freshUnauth), NOW);
    T.check("missing telemetry waits", dMiss.isWaiting());
    T.check("reason is MISSING_TELEMETRY", dMiss.hasReason(ResourceScheduler.ReasonCode.MISSING_TELEMETRY));
    T.eq("no destination selected on missing telemetry", "", dMiss.selectedDeviceId);

    // Only unauthorized devices -> BLOCKED
    ResourceScheduler.Decision dNone = ResourceScheduler.evaluate(j, req, Arrays.asList(freshUnauth, freshUnpaired), NOW);
    T.check("only unauthorized devices -> BLOCKED", dNone.isBlocked());
    T.check("reason is DEVICE_NOT_AUTHORIZED", dNone.hasReason(ResourceScheduler.ReasonCode.DEVICE_NOT_AUTHORIZED));

    // Future-skewed timestamp beyond CLOCK_SKEW_MS is treated as stale
    staleAuth.measuredAtMs = NOW + ResourceScheduler.CLOCK_SKEW_MS + 5_000L;
    T.check("future-skewed timestamp is stale", staleAuth.isStale(NOW));
  }

  private static void testOwnerSelectedDevice() {
    Jobs.Job j = draftJob("req-pin-1");
    ResourceScheduler.JobRequirements req = new ResourceScheduler.JobRequirements();
    req.selectedDeviceId = "phone:pinned";

    ResourceScheduler.DeviceCapacity pinned = healthyPhone("phone:pinned", "Pinned Phone", 4096);
    pinned.batteryPct = 12;
    pinned.charging = false;

    ResourceScheduler.DeviceCapacity other = healthyDesktop("pc:other", "Fast Desktop", 32768);

    // Must wait on pinned device; must NOT switch to Fast Desktop
    ResourceScheduler.Decision d = ResourceScheduler.evaluate(j, req, Arrays.asList(pinned, other), NOW);
    T.check("owner-selected device waiting does not reroute to another device", d.isWaiting());
    T.check("reason is LOW_BATTERY on pinned device", d.hasReason(ResourceScheduler.ReasonCode.LOW_BATTERY));
    T.eq("did not pick pc:other", "", d.selectedDeviceId);

    // Owner-selected device missing from pool -> BLOCKED, never switches to other
    ResourceScheduler.Decision missing = ResourceScheduler.evaluate(j, req, Collections.singletonList(other), NOW);
    T.check("missing owner-selected device blocks", missing.isBlocked());
    T.check("reason is OWNER_SELECTED_DEVICE_MISSING", missing.hasReason(ResourceScheduler.ReasonCode.OWNER_SELECTED_DEVICE_MISSING));

    // Owner-selected device unauthorized -> BLOCKED
    pinned.batteryPct = 90;
    pinned.ownerAuthorized = false;
    ResourceScheduler.Decision unauth = ResourceScheduler.evaluate(j, req, Arrays.asList(pinned, other), NOW);
    T.check("unauthorized owner-selected device blocks", unauth.isBlocked());
    T.check("reason is DEVICE_NOT_AUTHORIZED", unauth.hasReason(ResourceScheduler.ReasonCode.DEVICE_NOT_AUTHORIZED));
  }

  private static void testDeadlinesAndApprovals() {
    Jobs.Job j = draftJob("req-dead-1");
    ResourceScheduler.DeviceCapacity pc = healthyDesktop("pc:1", "PC", 16384);

    // Deadline passed -> BLOCKED
    ResourceScheduler.JobRequirements req = new ResourceScheduler.JobRequirements();
    req.deadlineAtMs = NOW - 1_000L;
    ResourceScheduler.Decision expiredDeadline = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("expired deadline blocks", expiredDeadline.isBlocked());
    T.check("reason is DEADLINE_EXPIRED", expiredDeadline.hasReason(ResourceScheduler.ReasonCode.DEADLINE_EXPIRED));

    // Approaching deadline caps reconsiderAtMs
    req.deadlineAtMs = NOW + 30_000L;
    pc.thermal = ResourceScheduler.ThermalState.SEVERE;
    ResourceScheduler.Decision capped = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("waiting before deadline still waits", capped.isWaiting());
    T.eq("reconsiderAtMs capped at deadline", NOW + 30_000L, capped.reconsiderAtMs);

    // Expired approval -> BLOCKED
    pc.thermal = ResourceScheduler.ThermalState.NOMINAL;
    req.deadlineAtMs = NOW + 600_000L;
    req.approvalExpiresAtMs = NOW - 500L;
    ResourceScheduler.Decision expApp = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("expired approval blocks", expApp.isBlocked());
    T.check("reason is APPROVAL_EXPIRED", expApp.hasReason(ResourceScheduler.ReasonCode.APPROVAL_EXPIRED));

    // Missing owner approval -> BLOCKED
    req.approvalExpiresAtMs = 0;
    req.ownerApproved = false;
    ResourceScheduler.Decision noApp = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("missing owner approval blocks", noApp.isBlocked());
    T.check("reason is APPROVAL_MISSING", noApp.hasReason(ResourceScheduler.ReasonCode.APPROVAL_MISSING));

    // Bot proposal (PROPOSED state) -> BLOCKED
    req.ownerApproved = true;
    j.state = Jobs.State.PROPOSED;
    ResourceScheduler.Decision prop = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("bot proposal blocks until owner approves", prop.isBlocked());
    T.check("proposal reason is APPROVAL_MISSING", prop.hasReason(ResourceScheduler.ReasonCode.APPROVAL_MISSING));
  }

  private static void testCancellation() {
    Jobs.Job j = draftJob("req-cancel-1");
    ResourceScheduler.DeviceCapacity pc = healthyDesktop("pc:1", "PC", 16384);
    ResourceScheduler.JobRequirements req = new ResourceScheduler.JobRequirements();

    j.state = Jobs.State.CANCELLED;
    ResourceScheduler.Decision c1 = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("cancelled job state blocks", c1.isBlocked());
    T.check("reason is CANCELLED", c1.hasReason(ResourceScheduler.ReasonCode.CANCELLED));

    j.state = Jobs.State.DRAFT;
    req.cancelled = true;
    ResourceScheduler.Decision c2 = ResourceScheduler.evaluate(j, req, Collections.singletonList(pc), NOW);
    T.check("cancelled flag blocks", c2.isBlocked());
    T.check("flag reason is CANCELLED", c2.hasReason(ResourceScheduler.ReasonCode.CANCELLED));
  }

  private static void testRecheckBeforeStart() {
    Jobs.Job j = draftJob("req-recheck-1");
    ResourceScheduler.JobRequirements req = new ResourceScheduler.JobRequirements();
    req.approvalExpiresAtMs = NOW + 60_000L;
    ResourceScheduler.DeviceCapacity phone = healthyPhone("phone:1", "Phone", 4096);

    // Pre-dispatch says DISPATCH
    T.check("initial evaluate says DISPATCH", ResourceScheduler.evaluate(j, req, Collections.singletonList(phone), NOW).canDispatch());

    // Right before start: battery drops
    phone.batteryPct = 15;
    ResourceScheduler.Decision rBat = ResourceScheduler.recheckBeforeStart(j, req, phone, NOW + 5_000L);
    T.check("recheck catches late low battery", rBat.isWaiting() && rBat.hasReason(ResourceScheduler.ReasonCode.LOW_BATTERY));

    // Right before start: cooling down
    phone.batteryPct = 80;
    phone.thermal = ResourceScheduler.ThermalState.SEVERE;
    ResourceScheduler.Decision rHot = ResourceScheduler.recheckBeforeStart(j, req, phone, NOW + 5_000L);
    T.check("recheck catches late cooling down", rHot.isWaiting() && rHot.hasReason(ResourceScheduler.ReasonCode.COOLING_DOWN));

    // Right before start: approval expired
    phone.thermal = ResourceScheduler.ThermalState.NOMINAL;
    ResourceScheduler.Decision rExp = ResourceScheduler.recheckBeforeStart(j, req, phone, NOW + 65_000L);
    T.check("recheck catches expired approval", rExp.isBlocked() && rExp.hasReason(ResourceScheduler.ReasonCode.APPROVAL_EXPIRED));

    // Right before start: cancelled
    j.state = Jobs.State.CANCELLED;
    ResourceScheduler.Decision rCan = ResourceScheduler.recheckBeforeStart(j, req, phone, NOW + 5_000L);
    T.check("recheck catches cancellation", rCan.isBlocked() && rCan.hasReason(ResourceScheduler.ReasonCode.CANCELLED));
  }

  private static void testDisconnectAfterDispatchAndSecondPhoneReconciliation() throws Exception {
    Fakes.Env e = Fakes.env();
    TestServer s = new TestServer(Files.createTempDirectory("rsched"));
    try {
      String token = "runner-token-sched-test-123456";
      long pcId = e.profiles.save(0, "Sched PC", Policy.Kind.PC, "https://127.0.0.1:" + s.port + "/v1", "m", s.fingerprint, null);
      Jobs jobs = new Jobs(e.db);
      JobMonitor mon = new JobMonitor(e.db, jobs, id -> new RunnerClient(e.profiles.get(id), token));

      int[] posts = {0};
      boolean[] failWith502 = {false};
      String[] lookupReply = {"{\"jobs\":[]}"};
      s.on("/runner/v1/jobs", ex -> {
        if (ex.getRequestMethod().equals("POST")) {
          posts[0]++;
          if (failWith502[0]) {
            TestServer.reply(ex, 502, "gateway timeout after dispatch");
          } else {
            TestServer.reply(ex, 200, "{\"job\":{\"id\":\"run-sched-1\",\"state\":\"queued\",\"last_seq\":0}}");
          }
        } else {
          TestServer.reply(ex, 200, lookupReply[0]);
        }
      });

      // 1. Pre-start recheck blocks dispatch when device heats up between evaluate and start -> 0 HTTP posts
      long j1 = jobs.create("Recheck job", e.bot, 0, 0, "PC", pcId, "cmd.ok", new JSONObject(), 0, 0);
      ResourceScheduler.DeviceCapacity pcFresh = healthyDesktop("pc:" + pcId, "My PC", 16384, "llama3");
      ResourceScheduler.JobRequirements req1 = new ResourceScheduler.JobRequirements();
      req1.model = "llama3";
      req1.memoryMb = 4096;

      ResourceScheduler.Decision dBlockedAtStart = mon.submitScheduled(
          j1,
          "main",
          req1,
          Collections.singletonList(pcFresh),
          devId -> {
            ResourceScheduler.DeviceCapacity hot = healthyDesktop("pc:" + pcId, "My PC", 16384, "llama3");
            hot.thermal = ResourceScheduler.ThermalState.CRITICAL;
            return hot;
          },
          null,
          NOW);
      T.check("submitScheduled aborts when recheckBeforeStart sees cooling down", dBlockedAtStart.isWaiting() && dBlockedAtStart.hasReason(ResourceScheduler.ReasonCode.COOLING_DOWN));
      T.eq("0 HTTP posts sent when recheck fails", 0, posts[0]);
      T.eq("job stays DRAFT when recheck fails", Jobs.State.DRAFT, jobs.get(j1).state);

      // 2. Disconnect after dispatch -> job moves to UNKNOWN (pending reconciliation)
      failWith502[0] = true;
      ResourceScheduler.Decision dSent = mon.submitScheduled(
          j1,
          "main",
          req1,
          Collections.singletonList(pcFresh),
          devId -> pcFresh,
          null,
          NOW);
      T.check("initial dispatch was eligible", dSent.canDispatch());
      T.eq("exactly 1 HTTP post sent", 1, posts[0]);
      Jobs.Job afterDrop = jobs.get(j1);
      T.eq("disconnect after dispatch moves job to UNKNOWN", Jobs.State.UNKNOWN, afterDrop.state);
      T.check("isPendingReconciliation is true", ResourceScheduler.isPendingReconciliation(afterDrop));
      T.check("canSecondDeviceRun is false while UNKNOWN", !ResourceScheduler.canSecondDeviceRun(afterDrop));

      // 3. Re-evaluating same job OR a second phone seeing the pending requestId is BLOCKED
      ResourceScheduler.Decision retryLocal = mon.submitScheduled(
          j1,
          "main",
          req1,
          Collections.singletonList(pcFresh),
          devId -> pcFresh,
          null,
          NOW + 10_000L);
      T.check("local retry while UNKNOWN is BLOCKED", retryLocal.isBlocked() && retryLocal.hasReason(ResourceScheduler.ReasonCode.PENDING_RECONCILIATION));
      T.eq("no second HTTP post sent while UNKNOWN", 1, posts[0]);

      // Simulate a second phone that has a fresh DRAFT copy with the same requestId and a shared reconciliation ledger
      Jobs.Job secondPhoneJob = draftJob(afterDrop.requestId);
      Set<String> pendingLedger = Collections.singleton(afterDrop.requestId);
      ResourceScheduler.Decision secondPhone = ResourceScheduler.evaluate(
          secondPhoneJob,
          req1,
          Collections.singletonList(healthyPhone("phone:second", "Second Phone", 8192, "llama3")),
          pendingLedger,
          NOW + 10_000L);
      T.check("second phone cannot repeat work while outcome is unknown", secondPhone.isBlocked());
      T.check("second phone reason is PENDING_RECONCILIATION", secondPhone.hasReason(ResourceScheduler.ReasonCode.PENDING_RECONCILIATION));
    } finally {
      s.stop();
    }
  }

  private static void testRunnerResourcesParserAndKvPersistence() throws Exception {
    JSONObject caps = new JSONObject(
        "{\"protocol\":1,\"resources\":{\"memory_total_mb\":16000,\"memory_available_mb\":8192,\"thermal\":\"nominal\",\"battery_pct\":null,\"charging\":null,\"on_ac_only\":true,\"models\":[\"llama3.2:8b\"],\"measured_at\":1760000000.0}}");
    ResourceScheduler.DeviceCapacity parsed = ResourceScheduler.parseRunnerResources("pc:7", "Ubuntu", caps, true, NOW);
    T.eq("parsed available memory", 8192L, parsed.availableMemoryMb);
    T.eq("parsed total memory", 16000L, parsed.totalMemoryMb);
    T.eq("parsed thermal", ResourceScheduler.ThermalState.NOMINAL, parsed.thermal);
    T.check("parsed onAcOnly", parsed.onAcOnly);
    T.check("parsed models", parsed.models != null && parsed.models.contains("llama3.2:8b"));
    T.eq("parsed measuredAtMs from epoch seconds", 1_760_000_000_000L, parsed.measuredAtMs);

    // Runner without resources block -> missing telemetry
    ResourceScheduler.DeviceCapacity missing = ResourceScheduler.parseRunnerResources("pc:8", "Old PC", new JSONObject("{\"protocol\":1}"), true, NOW);
    T.check("missing resources block has missing timestamp", missing.isMissingTimestamp());
    T.eq("missing memory stays null", null, missing.availableMemoryMb);

    // KV round-trip without DB schema change
    KV kv = Fakes.env().kv;
    ResourceScheduler.JobRequirements req = new ResourceScheduler.JobRequirements();
    req.model = "qwen2.5:14b";
    req.memoryMb = 8192;
    req.deadlineAtMs = NOW + 600_000L;
    req.selectedDeviceId = "pc:7";
    req.requireCharging = true;
    req.minBatteryPct = 35;
    ResourceScheduler.saveJobRequirements(kv, 42L, req);
    ResourceScheduler.JobRequirements loaded = ResourceScheduler.loadJobRequirements(kv, 42L);
    T.eq("KV round-trip model", "qwen2.5:14b", loaded.model);
    T.eq("KV round-trip memory", 8192L, loaded.memoryMb);
    T.eq("KV round-trip deadline", NOW + 600_000L, loaded.deadlineAtMs);
    T.eq("KV round-trip selectedDeviceId", "pc:7", loaded.selectedDeviceId);
    T.check("KV round-trip requireCharging", loaded.requireCharging);
    T.eq("KV round-trip minBatteryPct", 35, loaded.minBatteryPct);

    ResourceScheduler.saveDeviceSnapshot(kv, parsed);
    ResourceScheduler.DeviceCapacity loadedDev = ResourceScheduler.loadDeviceSnapshot(kv, "pc:7");
    T.check("KV round-trip device snapshot", loadedDev != null && Long.valueOf(8192L).equals(loadedDev.availableMemoryMb) && loadedDev.onAcOnly);

    ResourceScheduler.clearJobRequirements(kv, 42L);
    T.check("clearJobRequirements resets needs", !ResourceScheduler.loadJobRequirements(kv, 42L).hasDeclaredNeeds());

    // Schema stays v13
    T.eq("DB schema stays at v13", 13, Migrations.VERSION);
  }

  private static void testNeverGrantsShellOrMessaging() throws Exception {
    Path src = Paths.get("app/src/main/java/com/victorious/bots/ResourceScheduler.java");
    String text = new String(Files.readAllBytes(src), StandardCharsets.UTF_8);
    String[] forbidden = {
      "Runtime.getRuntime",
      "ProcessBuilder",
      "ActionGate.Sender",
      "DcaExecSender",
      "SmsManager",
      "ACTION_SENDTO",
      "import android.",
      "exec("
    };
    for (String bad : forbidden) {
      T.check("ResourceScheduler.java never references " + bad, !text.contains(bad));
    }
  }
}
