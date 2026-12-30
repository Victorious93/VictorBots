package com.victorious.bots;

import java.util.ArrayList;
import java.util.List;

/**
 * Read-only preview of what a conversation hand-off would carry (roadmap Phase 5, "Preview the selected turns,
 * task state and model needs before handing a conversation to one approved worker").
 *
 * <p>Pure Java. It sends nothing, starts nothing, writes nothing and reads no keys, memory or tool grants: it is given
 * only the selected messages, a task-state label and a model name, so those other things cannot appear in it by
 * construction. Credential-looking text in a selected turn is hidden with {@link Redact}. Replaced, pending, failed
 * and notice messages are never carried. The preview is not an approval: {@link #canHandOff} only says whether
 * the owner may be asked, and a missing model or an unapproved worker always blocks it. Model requests stay behind
 * Gateway and execution behind ActionGate and DroidCommand; none of that is changed here.
 */
public final class HandoffPreview {
  /** Longest turn text shown in the preview; longer text is cut and marked. */
  public static final int MAX_TURN_CHARS = 280;
  public static final String EXCLUDED = "Not included: provider keys, memory not tied to these turns, tool grants.";

  private final List<String> turns = new ArrayList<>();
  private final List<String> blockers = new ArrayList<>();
  private final String worker, task, model;
  private final int skipped;

  private HandoffPreview(String worker, String task, String model, int skipped) {
    this.worker = worker;
    this.task = task;
    this.model = model;
    this.skipped = skipped;
  }

  /**
   * @param selected the messages the owner picked, in order
   * @param workerName the one approved worker, or null/empty when none is approved
   * @param taskState a short state label of the task, or null when unknown
   * @param modelNeeded the model the task needs, or null when it needs no particular one
   * @param modelAvailable whether that model is currently available to the worker (ignored when none is needed)
   */
  public static HandoffPreview of(List<ChatHistory.Msg> selected, String workerName, String taskState, String modelNeeded,
      boolean modelAvailable) {
    return of(selected, workerName, taskState, modelNeeded, modelAvailable, true);
  }

  /**
   * Same as above, plus whether the owner's grant for this worker is still valid. An expired or revoked grant always
   * blocks the hand-off; the preview never renews it and never sends anything.
   */
  public static HandoffPreview of(List<ChatHistory.Msg> selected, String workerName, String taskState, String modelNeeded,
      boolean modelAvailable, boolean grantValid) {
    return of(selected, workerName, taskState, modelNeeded, modelAvailable, grantValid, false);
  }

  /**
   * Same as above, plus whether an earlier hand-off of these turns was sent but has no confirmed receipt yet. While that
   * is so, a second hand-off is blocked: the first may still be running, so repeating it could do the work twice. The
   * preview never repeats the send to recover the receipt and never marks the first one done or failed.
   */
  public static HandoffPreview of(List<ChatHistory.Msg> selected, String workerName, String taskState, String modelNeeded,
      boolean modelAvailable, boolean grantValid, boolean earlierSendUnconfirmed) {
    String w = workerName == null ? "" : workerName.trim();
    String m = modelNeeded == null ? "" : modelNeeded.trim();
    String t = taskState == null || taskState.trim().isEmpty() ? "unknown" : taskState.trim();
    int skip = 0;
    List<String> shown = new ArrayList<>();
    if (selected != null) {
      for (ChatHistory.Msg msg : selected) {
        boolean ok = msg.status.equals("done") && !msg.kind.equals("notice") && !msg.body.trim().isEmpty()
            && (msg.role.equals("user") || msg.role.equals("assistant"));
        if (!ok) {
          skip++;
          continue;
        }
        String text = Redact.text(msg.body.trim().replaceAll("\\s+", " "));
        if (text.length() > MAX_TURN_CHARS) text = text.substring(0, MAX_TURN_CHARS) + " [cut]";
        shown.add((msg.role.equals("user") ? "You: " : "Bot: ") + text);
      }
    }
    HandoffPreview p = new HandoffPreview(w, t, m, skip);
    p.turns.addAll(shown);
    if (w.isEmpty()) p.blockers.add("No approved worker is chosen.");
    if (shown.isEmpty()) p.blockers.add("No turns are selected.");
    if (!m.isEmpty() && !modelAvailable) p.blockers.add("The model \"" + m + "\" is not available to the worker. Nothing will fall back to another model.");
    if (!w.isEmpty() && !grantValid) p.blockers.add("The grant for \"" + w + "\" has expired or was revoked. Ask the owner to approve it again; nothing was renewed.");
    if (earlierSendUnconfirmed) p.blockers.add("An earlier hand-off of these turns was sent and has no confirmed receipt. It was not repeated and is not marked done or failed. Wait for the worker's report.");
    return p;
  }

  /** True only when nothing blocks asking the owner; this is not approval and sends nothing. */
  public boolean canHandOff() {
    return blockers.isEmpty();
  }

  public List<String> blockers() {
    return new ArrayList<>(blockers);
  }

  public List<String> turns() {
    return new ArrayList<>(turns);
  }

  public List<String> lines() {
    List<String> out = new ArrayList<>();
    out.add("Worker: " + (worker.isEmpty() ? "none" : worker));
    out.add("Task state: " + task);
    out.add("Model: " + (model.isEmpty() ? "no particular model needed" : model));
    out.add("Turns carried: " + turns.size() + (skipped > 0 ? " (" + skipped + " skipped: replaced, pending, failed or notice)" : ""));
    out.addAll(turns);
    out.add(EXCLUDED);
    for (String b : blockers) out.add("Blocked: " + b);
    out.add("Nothing has been sent. Your source chat stays as it is.");
    return out;
  }
}
