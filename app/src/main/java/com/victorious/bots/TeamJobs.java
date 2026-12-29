package com.victorious.bots;

import java.util.*;

/**
 * What a team chat shows about the jobs its bots proposed. Pure Java, no Android.
 *
 * Each line names the bot that proposed the job, the job and its state, then says what proves that state: only a
 * report from DroidCommand or the PC runner counts. A bot's reply saying something ran never does, and a job with no
 * answer is "not confirmed", never "done". Nothing here sends, retries or cancels a job.
 */
public final class TeamJobs {
  private TeamJobs() {}

  public static String backendName(Jobs.Job j) {
    switch (j.backend) {
      case "DCA": return "DroidCommand";
      case "PC": return "the PC runner";
      default: return "you";
    }
  }

  /** What the current state rests on, in plain words. */
  public static String evidence(Jobs.Job j) {
    boolean local = !"backend".equals(j.stateSource);
    switch (j.state) {
      case PROPOSED: return "Not sent. Only you can approve it.";
      case DRAFT: return "Not sent yet.";
      case SUBMITTING: return "Sent, with no answer yet, so it is not confirmed.";
      case QUEUED:
      case RUNNING:
      case AWAITING_APPROVAL: return "In progress, as reported by " + backendName(j) + ".";
      case COMPLETED: return local ? "Not confirmed by a backend." : "Confirmed by " + backendName(j) + ".";
      case FAILED: return local ? "Not confirmed by a backend." : "Reported by " + backendName(j) + ".";
      case CANCELLED: return local ? "Cancelled here. Nothing was sent, or it was stopped before it ran." : "Reported by " + backendName(j) + ".";
      case UNKNOWN: return "It may or may not have run. It was not repeated.";
      default: return "";
    }
  }

  /** One line for a job, for example: Ada's job “List apps”: Running. In progress, as reported by DroidCommand. */
  public static String line(Jobs.Job j, Map<Long, String> botNames) {
    String who = botNames.get(j.bot);
    String prefix = who == null ? "A bot's job" : who + "'s job";
    return prefix + " “" + j.title + "”: " + j.state.label + ". " + evidence(j);
  }

  /** Jobs this chat is still waiting on: sent, but not yet in a final state. */
  public static List<Jobs.Job> waiting(List<Jobs.Job> jobs) {
    List<Jobs.Job> out = new ArrayList<>();
    for (Jobs.Job j : jobs)
      if (j.state == Jobs.State.SUBMITTING || j.state == Jobs.State.QUEUED || j.state == Jobs.State.RUNNING || j.state == Jobs.State.AWAITING_APPROVAL || j.state == Jobs.State.UNKNOWN) out.add(j);
    return out;
  }

  /** Jobs created from one message, oldest first. */
  public static List<Jobs.Job> fromMessage(List<Jobs.Job> jobs, long messageId) {
    List<Jobs.Job> out = new ArrayList<>();
    for (Jobs.Job j : jobs) if (j.sourceMsg == messageId && messageId != 0) out.add(j);
    return out;
  }
}
