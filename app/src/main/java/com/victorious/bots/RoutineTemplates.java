package com.victorious.bots;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ready-made schedules for the existing routines feature. Applying a template only calls
 * {@link Routines#create}, so the new routine is switched off and uses the same scheduler, overlap
 * and missed-run rules. Templates never set a provider, a model, a policy or a tool.
 */
public final class RoutineTemplates {
  public static final class Template {
    public final String id, title, blurb, target, instruction, scheduleJson;

    Template(String id, String title, String blurb, String target, String instruction, String scheduleJson) {
      this.id = id;
      this.title = title;
      this.blurb = blurb;
      this.target = target;
      this.instruction = instruction;
      this.scheduleJson = scheduleJson;
    }
  }

  private static final List<Template> ALL = new ArrayList<>();

  static {
    ALL.add(new Template(
        "morning-brief",
        "Morning brief",
        "A short daily briefing at 08:00 in your time zone.",
        "PHONE",
        "Write a short morning brief for today. Include the date and a concise plan for the day. If you do not have a calendar, mail or other live source, say so plainly and do not invent events.",
        "{\"type\":\"daily\",\"time\":\"08:00\"}"));
    ALL.add(new Template(
        "evening-wrap",
        "Evening wrap-up",
        "A short daily wrap-up at 21:00 in your time zone.",
        "PHONE",
        "Write a short evening wrap-up. Summarise what was done if you have notes from me; otherwise ask what I should remember for tomorrow. Do not invent work I did not mention.",
        "{\"type\":\"daily\",\"time\":\"21:00\"}"));
    ALL.add(new Template(
        "weekly-review",
        "Weekly review",
        "A short review every Monday at 09:00 in your time zone.",
        "PHONE",
        "Write a short weekly review: what went well, what to do next week, and any loose ends. If you do not have notes for the week, say so plainly and do not invent them.",
        "{\"type\":\"weekly\",\"days\":[0],\"time\":\"09:00\"}"));
  }

  public static List<Template> all() {
    return Collections.unmodifiableList(ALL);
  }

  public static Template get(String id) {
    if (id != null) for (Template t : ALL) if (t.id.equals(id)) return t;
    throw new IllegalArgumentException("Unknown template.");
  }

  /**
   * Creates a routine from a template. Always switched off. Empty {@code name} or {@code instruction}
   * keeps the template's text. {@code tz} is required and validated.
   */
  public static long apply(Db db, String templateId, String name, long bot, String tz, String instruction) {
    Template t = get(templateId);
    if (!"PHONE".equals(t.target)) throw new IllegalArgumentException("This template can only create a phone routine.");
    if (bot <= 0) throw new IllegalArgumentException("Choose a bot for this routine.");
    String n = name == null ? "" : name.trim();
    if (n.isEmpty()) n = t.title;
    String instr = instruction == null ? "" : instruction.trim();
    if (instr.isEmpty()) instr = t.instruction;
    return Routines.create(db, n, bot, "PHONE", 0, instr, "", "{}", tz, t.scheduleJson, "skip", "skip");
  }

  private RoutineTemplates() {}
}
