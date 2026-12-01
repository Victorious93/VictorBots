package com.victorious.bots;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Pure rules for routine completion notices and the per-routine summary. Android posting lives in
 * {@code RoutineAlerts}. Notifications are opt-in (a preference, not a database column) and never
 * include the model's reply.
 */
public final class RoutineNotice {
  public static final String PREF_NOTIFY = "routines.notify";
  public static final String CHANNEL_ID = "routine_runs";
  public static final String ACTION = "com.victorious.bots.OPEN_ROUTINE";
  public static final String EXTRA_UID = "routine_uid";

  public static boolean wanted(KV kv) {
    return kv != null && "1".equals(kv.get(PREF_NOTIFY, "0"));
  }

  public static boolean decided(KV kv) {
    if (kv == null) return false;
    String v = kv.get(PREF_NOTIFY, "");
    return "0".equals(v) || "1".equals(v);
  }

  public static void setWanted(KV kv, boolean on) {
    if (kv != null) kv.put(PREF_NOTIFY, on ? "1" : "0");
  }

  public static boolean isOpen(String action) {
    return ACTION.equals(action);
  }

  /** True for a finished outcome worth a notice. A run that is still {@code started} is not. */
  public static boolean shouldNotify(boolean optedIn, String status) {
    if (!optedIn || status == null) return false;
    return status.equals("succeeded") || status.equals("failed") || status.equals("missed")
        || status.equals("skipped_overlap") || status.equals("unknown");
  }

  public static String ranOn(String target) {
    return "PC".equals(target) ? "This ran on your PC." : "This ran on this phone.";
  }

  public static String whereItRuns(String target) {
    return "PC".equals(target) ? "Runs on your PC" : "Runs on this phone";
  }

  public static String statusLabel(String status) {
    if (status == null) return "unknown";
    switch (status) {
      case "succeeded": return "succeeded";
      case "failed": return "failed";
      case "missed": return "missed";
      case "skipped_overlap": return "skipped (still running)";
      case "started": return "in progress";
      case "unknown": return "unknown";
      default: return status;
    }
  }

  public static String title(String name, String status) {
    String n = name == null || name.trim().isEmpty() ? "Routine" : name.trim();
    return n + " · " + statusLabel(status);
  }

  /** Completion text only: where it ran, the outcome, and a short error if any. Never the reply. */
  public static String body(String target, String status, String error) {
    StringBuilder b = new StringBuilder();
    b.append(ranOn(target));
    if ("failed".equals(status) || "unknown".equals(status) || "missed".equals(status) || "skipped_overlap".equals(status)) {
      b.append(' ').append("Outcome: ").append(statusLabel(status)).append('.');
    }
    if (error != null) {
      String e = error.trim();
      if (!e.isEmpty()) b.append(' ').append(clip(e, 180));
    }
    return b.toString();
  }

  public static String clip(String s, int n) {
    if (s == null) return "";
    if (s.length() <= n) return s;
    int end = n - 1;
    if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) end--;
    return s.substring(0, end) + "…";
  }

  public static String historyLine(String target, long scheduled, String status, String error) {
    String when = scheduled <= 0 ? "unknown time" : new java.util.Date(scheduled).toString();
    StringBuilder b = new StringBuilder();
    b.append(when).append(" — ").append(statusLabel(status)).append(" · ").append(ranOn(target));
    if (error != null && !error.isEmpty()) b.append(" (").append(error).append(')');
    return b.toString();
  }

  public static final class Summary {
    public final long id;
    public final String uid, name, target, scheduleText, overlap, missed;
    public final boolean enabled, onPhone;
    public final String whereItRuns;
    public final long succeeded, failed, missedCount, skipped, unknown, started;
    public final Long lastScheduled, nextRun;
    public final String lastStatus, lastError, lastRanOn;

    Summary(long id, String uid, String name, String target, String scheduleText, String overlap, String missed,
        boolean enabled, long succeeded, long failed, long missedCount, long skipped, long unknown, long started,
        Long lastScheduled, Long nextRun, String lastStatus, String lastError) {
      this.id = id;
      this.uid = uid;
      this.name = name;
      this.target = target;
      this.scheduleText = scheduleText;
      this.overlap = overlap;
      this.missed = missed;
      this.enabled = enabled;
      this.onPhone = !"PC".equals(target);
      this.whereItRuns = whereItRuns(target);
      this.succeeded = succeeded;
      this.failed = failed;
      this.missedCount = missedCount;
      this.skipped = skipped;
      this.unknown = unknown;
      this.started = started;
      this.lastScheduled = lastScheduled;
      this.nextRun = nextRun;
      this.lastStatus = lastStatus;
      this.lastError = lastError;
      this.lastRanOn = lastStatus == null ? "" : ranOn(target);
    }
  }

  public static Summary of(JSONObject routine, List<JSONObject> runs) {
    if (routine == null) throw new IllegalArgumentException("Routine no longer exists.");
    String target = routine.optString("target");
    long suc = 0, fail = 0, miss = 0, skip = 0, unk = 0, start = 0;
    Long lastAt = null;
    String lastSt = null, lastErr = "";
    if (runs != null) {
      for (JSONObject x : runs) {
        if (x == null) continue;
        String st = x.optString("status");
        if (st.equals("succeeded")) suc++;
        else if (st.equals("failed")) fail++;
        else if (st.equals("missed")) miss++;
        else if (st.equals("skipped_overlap")) skip++;
        else if (st.equals("unknown")) unk++;
        else if (st.equals("started")) start++;
        long sch = x.optLong("scheduled");
        if (lastAt == null || sch >= lastAt) {
          lastAt = sch;
          lastSt = st;
          lastErr = x.optString("error");
        }
      }
    }
    Long next = null;
    if (routine.has("next_run") && !routine.isNull("next_run") && !"PC".equals(target)) next = routine.optLong("next_run");
    return new Summary(
        routine.optLong("id"),
        routine.optString("uid"),
        routine.optString("name"),
        target,
        Routines.describe(routine.optString("schedule"), routine.optString("tz")),
        routine.optString("overlap"),
        routine.optString("missed"),
        routine.optInt("enabled") == 1,
        suc, fail, miss, skip, unk, start,
        lastAt,
        next,
        lastSt,
        lastErr);
  }

  public static Summary ofPhone(Db db, long id) {
    JSONObject r = db.one("SELECT * FROM routines WHERE id=?", id);
    if (r == null) throw new IllegalArgumentException("Routine no longer exists.");
    return of(r, db.rows("SELECT * FROM routine_runs WHERE routine=? ORDER BY scheduled DESC LIMIT 50", id));
  }

  public static String seenKey(String uid) {
    return "routines.seen." + (uid == null ? "" : uid);
  }

  /**
   * Completions in {@code runs} that are newer than the last baseline for this routine. The first
   * call only records the baseline so opening history once does not fire a backlog of notices.
   * Scheduled instants must already be milliseconds.
   */
  public static List<Routines.Finished> freshCompletions(String uid, String name, String target, List<JSONObject> runs, KV kv) {
    List<Routines.Finished> out = new ArrayList<>();
    if (kv == null) return out;
    long max = 0;
    if (runs != null) for (JSONObject x : runs) if (x != null) max = Math.max(max, x.optLong("scheduled"));
    String prev = kv.get(seenKey(uid), "");
    if (prev.isEmpty()) {
      kv.put(seenKey(uid), Long.toString(max));
      return out;
    }
    long seen;
    try {
      seen = Long.parseLong(prev);
    } catch (NumberFormatException e) {
      kv.put(seenKey(uid), Long.toString(max));
      return out;
    }
    if (runs != null) {
      for (JSONObject x : runs) {
        if (x == null) continue;
        long sch = x.optLong("scheduled");
        String st = x.optString("status");
        if (sch > seen && shouldNotify(true, st)) {
          out.add(new Routines.Finished(0, uid, name, target, st, x.optString("error"), sch));
        }
      }
    }
    if (max > seen) kv.put(seenKey(uid), Long.toString(max));
    return out;
  }

  /** Normalise a PC runner {@code runs} array (scheduled in seconds) to the phone row shape (ms). */
  public static List<JSONObject> fromRunner(JSONArray runs) {
    List<JSONObject> out = new ArrayList<>();
    if (runs == null) return out;
    for (int i = 0; i < runs.length(); i++) {
      JSONObject x = runs.optJSONObject(i);
      if (x == null) continue;
      JSONObject n = new JSONObject();
      try {
        double sch = x.optDouble("scheduled", 0);
        long ms = sch > 1e11 ? (long) sch : (long) (sch * 1000L);
        n.put("scheduled", ms);
        n.put("status", x.optString("status"));
        String note = x.optString("note");
        if (note.isEmpty() && x.has("job_state")) note = "job " + x.optString("job_state");
        n.put("error", note);
        out.add(n);
      } catch (org.json.JSONException ignored) {
      }
    }
    return out;
  }

  private RoutineNotice() {}
}
