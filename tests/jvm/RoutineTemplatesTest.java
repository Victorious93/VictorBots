import com.victorious.bots.*;
import com.victorious.bots.Policy.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Routine templates, completion-notice wording, summaries (roadmap PR order step 11). */
public final class RoutineTemplatesTest {
  static String read(String p) throws Exception {
    return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
  }

  static String code(String s) {
    return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
  }

  public static void main(String[] a) throws Exception {
    List<RoutineTemplates.Template> all = RoutineTemplates.all();
    T.check("three starter templates", all.size() == 3);
    Set<String> ids = new HashSet<>();
    boolean morning = false;
    for (RoutineTemplates.Template t : all) {
      T.check("template id unique: " + t.id, ids.add(t.id));
      T.check("template " + t.id + " is a phone routine", "PHONE".equals(t.target));
      T.check("template " + t.id + " has a title", t.title != null && !t.title.trim().isEmpty());
      T.check("template " + t.id + " blurb is English prose", t.blurb != null && t.blurb.contains(" "));
      T.check("template " + t.id + " instruction does not invent sources", t.instruction.toLowerCase(Locale.ROOT).contains("do not invent") || t.instruction.contains("say so"));
      Routines.validate(t.target, "America/New_York", t.scheduleJson, "{}");
      if ("morning-brief".equals(t.id)) {
        morning = true;
        T.check("morning brief is daily at 08:00", t.scheduleJson.contains("\"daily\"") && t.scheduleJson.contains("08:00"));
      }
    }
    T.check("includes morning brief", morning);
    T.throwsIae("unknown template refused", () -> RoutineTemplates.get("no-such"));
    T.throwsIae("null template refused", () -> RoutineTemplates.get(null));

    Fakes.Env e = Fakes.env();
    long rid = RoutineTemplates.apply(e.db, "morning-brief", "", e.bot, "UTC", "");
    JSONObject row = e.db.one("SELECT * FROM routines WHERE id=?", rid);
    T.eq("template uses the template title when name is blank", "Morning brief", row.optString("name"));
    T.eq("template routine starts switched OFF", 0, row.optInt("enabled"));
    T.eq("template is a phone routine", "PHONE", row.optString("target"));
    T.eq("template does not set a profile", true, row.isNull("profile") || row.optLong("profile") == 0);
    T.check("template instruction kept", row.optString("instruction").contains("morning brief"));
    T.eq("no tool on a phone template", "", row.optString("tool"));
    T.eq("disabled template never runs", 0, Routines.tick(e.db, System.currentTimeMillis() + 10_000_000, r -> 1L).started);

    long custom = RoutineTemplates.apply(e.db, "weekly-review", "Monday notes", e.bot, "Europe/London", "Custom instruction");
    JSONObject c = e.db.one("SELECT * FROM routines WHERE id=?", custom);
    T.eq("custom name kept", "Monday notes", c.optString("name"));
    T.eq("custom instruction kept", "Custom instruction", c.optString("instruction"));
    T.eq("custom template also starts off", 0, c.optInt("enabled"));
    T.eq("weekly review is weekly", true, c.optString("schedule").contains("weekly"));

    T.throwsIae("apply needs a bot", () -> RoutineTemplates.apply(e.db, "morning-brief", "x", 0, "UTC", ""));
    T.throwsIae("apply validates the time zone", () -> RoutineTemplates.apply(e.db, "evening-wrap", "x", e.bot, "Mars/Base", ""));

    // A due template run under PC-only policy with only a cloud default is refused; nothing is sent.
    Fakes.Env ev = Fakes.env();
    ev.profiles.setDefault(ev.cloud);
    ev.kv.put(Profiles.GLOBAL_POLICY, Mode.PC_ONLY.id);
    long refusedId = RoutineTemplates.apply(ev.db, "evening-wrap", "", ev.bot, "UTC", "");
    T.eq("PC-only fixture also starts off", 0, ev.db.one("SELECT enabled e FROM routines WHERE id=?", refusedId).optInt("e"));
    Routines.setEnabled(ev.db, refusedId, true);
    long due = ev.db.one("SELECT next_run n FROM routines WHERE id=?", refusedId).optLong("n");
    Routines.PhoneRunner throughGateway = r -> {
      Gateway.Req q = new Gateway.Req();
      q.purpose = Purpose.ROUTINE;
      q.botId = r.optLong("bot");
      q.turns = Arrays.asList(new Rules.Turn("system", "s"), new Rules.Turn("user", r.optString("instruction")));
      ev.gateway.run(q);
      return 1L;
    };
    Routines.Tick denied = Routines.tick(ev.db, due + 1000, throughGateway);
    T.eq("phone routine under PC-only is a failed run", 1, denied.failed);
    T.eq("and starts exactly one attempt", 1, denied.started);
    T.eq("nothing was sent to a provider", 0, ev.calls.size());
    T.check("refusal is recorded", ev.db.one("SELECT error err FROM routine_runs WHERE status='failed'").optString("err").toLowerCase(Locale.ROOT).contains("pc") || ev.db.one("SELECT error err FROM routine_runs WHERE status='failed'").optString("err").contains("Nothing was sent"));
    T.eq("failed run is in tick.finished", 1, denied.finished.size());
    T.eq("  with status failed", "failed", denied.finished.get(0).status);

    // Notice wording and opt-in.
    T.check("opt-in defaults off", !RoutineNotice.wanted(ev.kv) && !RoutineNotice.decided(ev.kv));
    T.check("no notice while opted out", !RoutineNotice.shouldNotify(false, "succeeded"));
    T.check("no notice for an in-progress run", !RoutineNotice.shouldNotify(true, "started"));
    for (String st : new String[] {"succeeded", "failed", "missed", "skipped_overlap", "unknown"}) {
      T.check("notice for " + st, RoutineNotice.shouldNotify(true, st));
    }
    RoutineNotice.setWanted(ev.kv, true);
    T.check("opt-in recorded", RoutineNotice.wanted(ev.kv) && RoutineNotice.decided(ev.kv));
    RoutineNotice.setWanted(ev.kv, false);
    T.check("opt-out recorded", !RoutineNotice.wanted(ev.kv) && RoutineNotice.decided(ev.kv));

    T.eq("phone ran-on label", "This ran on this phone.", RoutineNotice.ranOn("PHONE"));
    T.eq("PC ran-on label", "This ran on your PC.", RoutineNotice.ranOn("PC"));
    T.eq("where a phone routine runs", "Runs on this phone", RoutineNotice.whereItRuns("PHONE"));
    T.eq("where a PC routine runs", "Runs on your PC", RoutineNotice.whereItRuns("PC"));
    T.check("success title names the routine", RoutineNotice.title("Morning brief", "succeeded").equals("Morning brief · succeeded"));
    T.check("phone success body names the phone and omits the reply", RoutineNotice.body("PHONE", "succeeded", "").equals("This ran on this phone."));
    String failedBody = RoutineNotice.body("PC", "failed", "Policy keeps unattended work on your PC; it never falls back to cloud. Nothing was sent.");
    T.check("failed body names the PC", failedBody.startsWith("This ran on your PC."));
    T.check("failed body includes the short error", failedBody.contains("never falls back"));
    T.check("notice body has no instruction text", !failedBody.toLowerCase(Locale.ROOT).contains("morning"));
    String longErr = RoutineNotice.body("PHONE", "failed", repeat("e", 400));
    T.check("long error is clipped", longErr.length() < 250 && longErr.endsWith("…"));
    String emoji = RoutineNotice.clip("😀😀😀😀", 5);
    T.check("clip does not split a surrogate pair", emoji.endsWith("…") && !Character.isHighSurrogate(emoji.charAt(emoji.length() - 2)));
    T.check("history line includes the ran-on label", RoutineNotice.historyLine("PHONE", 1L, "succeeded", "").contains("This ran on this phone."));

    // Summary from phone runs.
    Fakes.Env es = Fakes.env();
    long sid = RoutineTemplates.apply(es.db, "morning-brief", "Brief", es.bot, "UTC", "");
    Routines.setEnabled(es.db, sid, true);
    long sDue = es.db.one("SELECT next_run n FROM routines WHERE id=?", sid).optLong("n");
    Routines.tick(es.db, sDue + 1000, r -> 1L);
    RoutineNotice.Summary sum = RoutineNotice.ofPhone(es.db, sid);
    T.eq("summary name", "Brief", sum.name);
    T.check("summary says it runs on the phone", sum.onPhone && "Runs on this phone".equals(sum.whereItRuns));
    T.eq("summary succeeded count", 1L, sum.succeeded);
    T.eq("summary last status", "succeeded", sum.lastStatus);
    T.eq("summary last ran-on", "This ran on this phone.", sum.lastRanOn);
    T.check("summary has a next run after a phone tick", sum.nextRun != null);
    T.throwsIae("summary of a missing routine", () -> RoutineNotice.ofPhone(es.db, 999999));

    // Fresh PC completions: first fetch is a baseline, later ones notify.
    Fakes.MemKV kv = new Fakes.MemKV();
    JSONArray first = new JSONArray()
        .put(new JSONObject().put("scheduled", 1000).put("status", "succeeded").put("note", ""))
        .put(new JSONObject().put("scheduled", 2000).put("status", "failed").put("note", "offline"));
    List<JSONObject> rows = RoutineNotice.fromRunner(first);
    T.eq("runner seconds become milliseconds", 1_000_000L, rows.get(0).optLong("scheduled"));
    T.eq("already-ms values stay ms", true, RoutineNotice.fromRunner(new JSONArray().put(new JSONObject().put("scheduled", 1_700_000_000_000L).put("status", "succeeded"))).get(0).optLong("scheduled") == 1_700_000_000_000L);
    List<Routines.Finished> baseline = RoutineNotice.freshCompletions("u1", "Nightly", "PC", rows, kv);
    T.eq("first fetch does not backfill notices", 0, baseline.size());
    JSONArray later = new JSONArray()
        .put(new JSONObject().put("scheduled", 1000).put("status", "succeeded"))
        .put(new JSONObject().put("scheduled", 2000).put("status", "failed"))
        .put(new JSONObject().put("scheduled", 3000).put("status", "succeeded"));
    List<Routines.Finished> neu = RoutineNotice.freshCompletions("u1", "Nightly", "PC", RoutineNotice.fromRunner(later), kv);
    T.eq("only the new completion is reported", 1, neu.size());
    T.eq("  and is the later one", "succeeded", neu.get(0).status);
    T.eq("  labelled as a PC run", "PC", neu.get(0).target);
    T.eq("a replay reports nothing more", 0, RoutineNotice.freshCompletions("u1", "Nightly", "PC", RoutineNotice.fromRunner(later), kv).size());
    JSONArray startedOnly = new JSONArray().put(new JSONObject().put("scheduled", 4000).put("status", "started"));
    T.eq("in-progress runner rows are not notified", 0, RoutineNotice.freshCompletions("u1", "Nightly", "PC", RoutineNotice.fromRunner(startedOnly), kv).size());

    // Tick.finished captures missed and overlap too.
    Fakes.Env et = Fakes.env();
    long tid = Routines.create(et.db, "T", et.bot, "PHONE", 0, "do", "", "{}", "UTC", "{\"type\":\"interval\",\"minutes\":15}", "skip", "skip");
    Routines.setEnabled(et.db, tid, true);
    long tDue = et.db.one("SELECT next_run n FROM routines WHERE id=?", tid).optLong("n");
    et.db.update("UPDATE routines SET next_run=?", tDue - 3_600_000);
    Routines.Tick missed = Routines.tick(et.db, tDue + 5000, r -> 1L);
    T.eq("missed finished event", 1, missed.finished.size());
    T.eq("  status missed", "missed", missed.finished.get(0).status);

    // Source and manifest guards.
    String notice = code(read("app/src/main/java/com/victorious/bots/RoutineNotice.java"));
    String templates = code(read("app/src/main/java/com/victorious/bots/RoutineTemplates.java"));
    String routines = code(read("app/src/main/java/com/victorious/bots/Routines.java"));
    T.check("RoutineNotice is pure Java", !notice.contains("android.") && !notice.contains("java.net"));
    T.check("RoutineTemplates is pure Java", !templates.contains("android.") && !templates.contains("java.net"));
    T.check("Routines stays pure Java", !routines.contains("android."));
    T.check("templates only create via Routines.create", templates.contains("Routines.create") && !templates.contains("enabled=1") && !templates.contains("setEnabled"));
    T.check("templates never mention a provider or policy", !templates.contains("Gateway") && !templates.contains("Provider") && !templates.contains("policy"));
    String alerts = code(read("app/src/main/java/com/victorious/bots/RoutineAlerts.java"));
    T.check("alerts require an opt-in before posting", alerts.contains("RoutineNotice.wanted") && alerts.contains("permissionGranted"));
    T.check("alerts PendingIntents are immutable", alerts.contains("FLAG_IMMUTABLE") && !alerts.contains("FLAG_MUTABLE"));
    T.check("alerts request POST_NOTIFICATIONS only on API 33+", alerts.contains("POST_NOTIFICATIONS") && alerts.contains("SDK_INT < 33"));
    T.check("alerts do not start a service or exact alarm", !alerts.contains("AlarmManager") && !alerts.contains("startForeground") && !alerts.contains("startService"));
    T.check("body(target,status,error) only", notice.contains("body(String target, String status, String error)"));
    T.check("open-routine action matches", RoutineNotice.isOpen(RoutineNotice.ACTION) && !RoutineNotice.isOpen("android.intent.action.MAIN") && !RoutineNotice.isOpen(null));
    T.check("open intent extra is only the uid", RoutineNotice.EXTRA_UID.equals("routine_uid"));

    String man = read("app/src/main/AndroidManifest.xml");
    T.check("POST_NOTIFICATIONS declared", man.contains("android.permission.POST_NOTIFICATIONS"));
    T.check("existing background permissions kept", man.contains("android.permission.INTERNET") && man.contains("android.permission.RECEIVE_BOOT_COMPLETED"));
    T.eq("exactly three uses-permission entries", 3, man.split("<uses-permission", -1).length - 1);
    T.check("no exact-alarm or foreground-service permission", !man.contains("SCHEDULE_EXACT_ALARM") && !man.contains("USE_EXACT_ALARM") && !man.contains("FOREGROUND_SERVICE") && !man.contains("REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"));
    T.eq("OPEN_ROUTINE action declared once", 1, man.split("com.victorious.bots.OPEN_ROUTINE", -1).length - 1);
    T.check("OPEN_ROUTINE is on MainActivity", man.contains("com.victorious.bots.OPEN_ROUTINE"));
    T.eq("exported components are MainActivity, QuickAskTile and the text-only ShareActivity", 3, man.split("android:exported=\"true\"", -1).length - 1);
    T.check("RoutineService stays unexported", man.contains("android:name=\".RoutineService\" android:exported=\"false\""));

    String service = code(read("app/src/main/java/com/victorious/bots/RoutineService.java"));
    T.check("phone job still uses JobScheduler only", service.contains("setPeriodic") && !service.contains("AlarmManager") && !service.contains("setExact") && !service.contains("startForeground"));
    T.check("service posts notices from tick results", service.contains("RoutineAlerts.post") && service.contains("tick.finished"));

    String more = read("app/src/main/java/com/victorious/bots/MoreScreens.java");
    T.check("templates are offered on the Routines screen", more.contains("Use a template") && more.contains("RoutineTemplates.apply"));
    T.check("first enable asks before requesting permission", more.contains("Notify you when a run finishes?") && more.contains("maybeOfferNotify"));
    T.check("summary screen exists", more.contains("routineSummary") && more.contains("LAST RUN"));
    T.check("English UI on the routines screen", more.contains("This ran on") || more.contains("lastRanOn") || more.contains("RoutineNotice.ranOn") || more.contains("s.lastRanOn"));

    String main = read("app/src/main/java/com/victorious/bots/MainActivity.java");
    int s0 = main.indexOf("private void handleRoutineOpen"), s1 = main.indexOf("private void quickOpen");
    if (s1 < 0) s1 = main.indexOf("// ---- Quick-ask");
    T.check("routine-open handler located", s0 > 0);
    String handler = s0 > 0 ? code(main.substring(s0, s0 + 800)) : "";
    T.check("routine-open takes only the uid extra", handler.contains("getStringExtra") && handler.contains("EXTRA_UID") && !handler.contains("getStringExtra(\"text"));
    T.check("routine-open does not send", !handler.contains("app.ask") && !handler.contains("gateway.run") && !handler.contains("doSend"));

    for (String bad : new String[] {"AlarmManager", "setExactAndAllowWhileIdle", "setAlarmClock", "startForeground", "ForegroundService", "SCHEDULE_EXACT_ALARM"}) {
      T.check("MoreScreens has no " + bad, !more.contains(bad));
    }

    String icon = read("app/src/main/res/drawable/ic_routine_notice.xml");
    T.check("notice icon uses the neon palette, no colour literal", icon.contains("@color/vb_fg") && !icon.matches("(?s).*#[0-9a-fA-F]{6,8}.*") && !icon.contains("@android:color"));

    T.done();
  }

  static String repeat(String s, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < n; i++) b.append(s);
    return b.toString();
  }
}
