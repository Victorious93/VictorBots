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

  /**
   * What a job is bound to, in plain words: the bot that proposed it, the paired device (the profile it was sent
   * through) and the run the backend gave back. A missing piece reads "none", never a guess, and a run id only
   * appears once the backend has reported one. Read-only: it sends, retries and cancels nothing.
   */
  public static String binding(Jobs.Job j, Map<Long, String> botNames, Map<Long, String> deviceNames) {
    String bot = botNames.get(j.bot);
    String device = deviceNames.get(j.profile);
    String run = j.remoteId == null || j.remoteId.isEmpty() ? "none yet" : j.remoteId;
    return "Bot: " + (bot == null ? "none" : bot) + ". Device: " + (device == null ? "none" : device) + " (" + backendName(j) + "). Run: " + run + ".";
  }

  /**
   * Where the owner's approval stands, from the job's state alone. A job only leaves PROPOSED when the owner accepts
   * it and only leaves DRAFT when the owner taps Run, so any later state means the owner approved the send. A job
   * waiting in the backend's own approval step is named as waiting for you there. Read-only.
   */
  public static String approval(Jobs.Job j) {
    switch (j.state) {
      case PROPOSED: return "Your approval: not given. Nothing was sent.";
      case DRAFT: return "Your approval: accepted, but you have not tapped Run. Nothing was sent.";
      case AWAITING_APPROVAL: return "Your approval: you sent it. Now waiting for your approval in " + (j.backend.equals("DCA") ? "Victorious Browser" : backendName(j)) + ".";
      case SUBMITTING:
      case QUEUED:
      case RUNNING:
      case COMPLETED:
      case FAILED:
      case CANCELLED:
      case UNKNOWN: return "Your approval: you sent it.";
      default: return "";
    }
  }

  /**
   * The kind of action a job asks for, from its tool name only (no arguments, result or error). A blank tool reads
   * "none named", and a long or multi-line name is cut so it cannot fill the screen. Read-only.
   */
  public static String action(Jobs.Job j) {
    String t = j.tool == null ? "" : j.tool.replaceAll("\\s+", " ").trim();
    if (t.isEmpty()) return "Action: none named.";
    if (t.length() > 60) t = t.substring(0, 60) + "...";
    return "Action: " + t + ".";
  }

  /** Jobs this chat is still waiting on: sent, but not yet in a final state. */
  public static List<Jobs.Job> waiting(List<Jobs.Job> jobs) {
    List<Jobs.Job> out = new ArrayList<>();
    for (Jobs.Job j : jobs)
      if (j.state == Jobs.State.SUBMITTING || j.state == Jobs.State.QUEUED || j.state == Jobs.State.RUNNING || j.state == Jobs.State.AWAITING_APPROVAL || j.state == Jobs.State.UNKNOWN) out.add(j);
    return out;
  }

  /**
   * What pressing Stop can do about a team chat's sent jobs. Only real cancel paths are used: the PC runner's cancel
   * request, and a local cancel of a DroidCommand job that still waits for browser approval (it has not run).
   * DroidCommand has no cancel request once it is running, and a job with no answer yet (sent or unknown) cannot be
   * cancelled before its state is known, so those are listed as left running. Nothing is resent.
   */
  public static final class StopPlan {
    public final List<Jobs.Job> askPc = new ArrayList<>();
    public final List<Jobs.Job> cancelHere = new ArrayList<>();
    public final List<Jobs.Job> cannot = new ArrayList<>();

    public boolean isEmpty() {
      return askPc.isEmpty() && cancelHere.isEmpty() && cannot.isEmpty();
    }

    /** One plain paragraph for the confirm dialog. */
    public String summary() {
      StringBuilder b = new StringBuilder();
      if (!askPc.isEmpty()) b.append(count(askPc.size())).append(" on your PC: VictorBots asks the PC runner to cancel ").append(askPc.size() == 1 ? "it" : "them").append(". A job shows Cancelled only when the runner reports it.\n");
      if (!cancelHere.isEmpty()) b.append(count(cancelHere.size())).append(" waiting for approval in Victorious Browser: cancelled here, since ").append(cancelHere.size() == 1 ? "it has" : "they have").append(" not run.\n");
      if (!cannot.isEmpty()) b.append(count(cannot.size())).append(" can't be cancelled from here (running in DroidCommand, or no answer yet) and keep").append(cannot.size() == 1 ? "s" : "").append(" going.");
      return b.toString().trim();
    }

    private static String count(int n) {
      return n == 1 ? "1 job" : n + " jobs";
    }
  }

  public static StopPlan stopPlan(List<Jobs.Job> jobs) {
    StopPlan p = new StopPlan();
    for (Jobs.Job j : waiting(jobs)) {
      boolean pcActive = j.backend.equals("PC") && (j.state == Jobs.State.QUEUED || j.state == Jobs.State.RUNNING || j.state == Jobs.State.AWAITING_APPROVAL);
      if (pcActive && !j.remoteId.isEmpty()) p.askPc.add(j);
      else if (j.backend.equals("DCA") && j.state == Jobs.State.AWAITING_APPROVAL) p.cancelHere.add(j);
      else p.cannot.add(j);
    }
    return p;
  }

  /** Jobs created from one message, oldest first. */
  public static List<Jobs.Job> fromMessage(List<Jobs.Job> jobs, long messageId) {
    List<Jobs.Job> out = new ArrayList<>();
    for (Jobs.Job j : jobs) if (j.sourceMsg == messageId && messageId != 0) out.add(j);
    return out;
  }
}
