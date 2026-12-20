package com.victorious.bots;

import java.text.SimpleDateFormat;
import java.util.*;
import org.json.JSONObject;

/**
 * Read-only PC session status for one bot (roadmap "Planned: PC session status per bot", PR #141).
 *
 * <p>The only records this app keeps about a bot's PC work are its saved PC job records (the {@code jobs} table,
 * backend {@code PC}). This class reads those records and the bot's current PC association and builds a display
 * card. It never writes, never opens a network connection, never sends a prompt or message, never changes a
 * provider and never starts, checks or retries a job. VictorLinux owns sessions; VictorSMS owns review and sending.
 *
 * <p>Rules:
 * <ul>
 *   <li>Only jobs whose {@code bot} is exactly this bot are read, so one bot never sees another bot's record.
 *   <li>The bot's PC association is the PC profile its jobs would run on: the workspace runner profile
 *       ({@link Profiles#runnerProfile()}). If there is none (revoked), or the job ran on a different PC profile
 *       (switched), the old record is cleared and the status is unknown.
 *   <li>Missing data is "unknown", never idle, active or zero. The PC job records store no model, so the model is
 *       always unknown.
 *   <li>A state the PC runner reported is a snapshot from the last time the phone heard from the PC; it is labelled
 *       stale, because opening the card never asks the PC. Local states are never shown as reported by the PC.
 * </ul>
 */
public final class SessionStatus {
  public static final String UNKNOWN = "unknown";

  public enum Freshness { UNKNOWN, STALE, NOT_REPORTED }

  public static final class Card {
    public long bot;
    public boolean botExists;
    public String botName = "";
    /** True when a saved record is shown. False means unknown (missing, cleared or never recorded). */
    public boolean hasRecord;
    /** True when an older record existed for this bot but was cleared (association revoked or switched). */
    public boolean cleared;
    public String host = UNKNOWN;
    public String model = UNKNOWN;
    public String jobState = UNKNOWN;
    public String jobTitle = "";
    public String updated = UNKNOWN;
    public long updatedAt;
    public Freshness freshness = Freshness.UNKNOWN;
    public String association = "";
    public String note = "";

    /** Lines shown on the card, in order. */
    public List<String> lines() {
      List<String> out = new ArrayList<>();
      out.add("Host: " + host);
      out.add("Model: " + model);
      out.add("Job state: " + jobState);
      out.add("Updated: " + updated);
      out.add("Freshness: " + freshnessLabel());
      return out;
    }

    public String freshnessLabel() {
      switch (freshness) {
        case STALE: return "stale snapshot (last state the PC runner reported to this phone; the PC was not asked now)";
        case NOT_REPORTED: return "not reported by the PC runner";
        default: return UNKNOWN;
      }
    }
  }

  /** Bots the owner can pick, in name order. Reads only. */
  public static List<JSONObject> bots(Db db) {
    return db.rows("SELECT id,name FROM bots ORDER BY name COLLATE NOCASE, id");
  }

  public static Card forBot(Db db, Profiles profiles, long botId) {
    Card c = new Card();
    c.bot = botId;
    JSONObject b = botId == 0 ? null : db.one("SELECT id,name FROM bots WHERE id=?", botId);
    if (b == null) {
      c.note = "Unknown: this bot no longer exists.";
      return c;
    }
    c.botExists = true;
    c.botName = clean(b.optString("name"), 80);

    // Latest saved PC job record that belongs to exactly this bot.
    JSONObject job = db.one("SELECT id,profile,title,state,state_source,updated FROM jobs WHERE bot=? AND backend='PC' ORDER BY updated DESC, id DESC LIMIT 1", botId);
    if (job == null) {
      c.note = "Unknown: no PC job is recorded for this bot. Opening this card does not ask the PC.";
      describeAssociation(c, profiles.runnerProfile());
      return c;
    }

    Profile runner = profiles.runnerProfile();
    if (runner == null) {
      c.cleared = true;
      c.association = "No PC profile is configured.";
      c.note = "Unknown: this bot's PC association was removed, so its old PC status was cleared.";
      return c;
    }
    long jobProfile = job.optLong("profile", 0);
    Profile jp = jobProfile == 0 ? null : profiles.get(jobProfile);
    if (jp == null || jp.kind != Policy.Kind.PC) {
      c.cleared = true;
      describeAssociation(c, runner);
      c.note = "Unknown: the PC profile this bot's last PC job used no longer exists, so its old PC status was cleared.";
      return c;
    }
    if (jp.id != runner.id) {
      c.cleared = true;
      describeAssociation(c, runner);
      c.note = "Unknown: this bot's PC association was switched to another PC profile, so the status from the previous PC was cleared.";
      return c;
    }

    c.hasRecord = true;
    describeAssociation(c, runner);
    String host = jp.base.isEmpty() ? "" : Hosts.host(jp.base);
    c.host = host == null || host.isEmpty() || host.equals("?") ? UNKNOWN : clean(host, 120);
    c.model = UNKNOWN; // PC job records do not store a model; never guessed from profile settings.
    c.jobTitle = clean(job.optString("title"), 120);
    Jobs.State st;
    try {
      st = Jobs.State.valueOf(job.optString("state"));
    } catch (IllegalArgumentException e) {
      st = null;
    }
    boolean reported = st != null && "backend".equals(job.optString("state_source")) && st.backendReported();
    if (st == null) {
      c.jobState = UNKNOWN;
      c.freshness = Freshness.UNKNOWN;
    } else if (reported) {
      c.jobState = st.label + " (reported by the PC runner)";
      c.freshness = Freshness.STALE;
    } else {
      c.jobState = st.label + " (not reported by the PC runner)";
      c.freshness = Freshness.NOT_REPORTED;
    }
    long up = job.optLong("updated", 0);
    if (up > 0) {
      c.updatedAt = up;
      c.updated = new SimpleDateFormat("MMM d, yyyy HH:mm", Locale.US).format(new Date(up)) + " (phone time)";
    }
    c.note = "Read-only. Opening this card sends nothing, changes no provider and starts or retries no job.";
    return c;
  }

  private static void describeAssociation(Card c, Profile runner) {
    c.association = runner == null ? "No PC profile is configured." : "PC profile for jobs: " + clean(runner.name, 60) + (runner.isVictorLinux() ? " (VictorLinux preset)" : "");
  }

  /** Redacts secrets, strips control and bidi characters, and bounds the length. */
  public static String clean(String s, int max) {
    if (s == null) return "";
    String r = Redact.snippet(s, max);
    StringBuilder o = new StringBuilder();
    for (int i = 0; i < r.length(); i++) {
      char ch = r.charAt(i);
      if (Character.isISOControl(ch) || (ch >= '\u202a' && ch <= '\u202e') || (ch >= '\u2066' && ch <= '\u2069') || ch == '\u200e' || ch == '\u200f') continue;
      o.append(ch);
    }
    return o.toString();
  }

  private SessionStatus() {}
}
