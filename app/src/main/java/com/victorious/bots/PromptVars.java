package com.victorious.bots;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Victorious Framework: prompt variables in a bot's own instructions. Pure Java: no network, database or key.
 *
 * <p>Each time a request is built, {@code {{date}}}, {@code {{time}}}, {@code {{weekday}}}, {@code {{datetime}}},
 * {@code {{model}}} and {@code {{bot}}} (also {@code {{char}}}) in the bot's instructions are replaced by the phone's
 * current local date and time, the model the request asks for, and the bot's name. Only the bot's instructions are
 * expanded: memory, summaries, attachments, tool results and other bots' messages are never touched, so outside text
 * cannot pull a value in. Unknown names, and anything that is not exactly a known name in double braces, stay as typed.
 * Nothing is stored: the saved instructions keep the variables.
 */
public final class PromptVars {
  /** The names offered in the bot editor, in display order. */
  public static final String[] NAMES = {"date", "time", "weekday", "datetime", "model", "bot"};

  /** One line for the bot editor. */
  public static final String HINT =
      "Variables: {{date}}, {{time}}, {{weekday}}, {{datetime}}, {{model}} and {{bot}} are filled in from this phone's"
          + " clock, the model asked for and the bot's name each time a message is sent. The saved instructions keep them.";

  /** Used when no model is named (the provider's or DroidCommand's default). */
  public static final String DEFAULT_MODEL = "the default model";

  private static final Pattern VAR = Pattern.compile("\\{\\{\\s*([A-Za-z]{1,12})\\s*\\}\\}");

  /** Replaced in tests only. */
  interface Clock {
    long now();
  }

  static Clock clock = System::currentTimeMillis;

  /** Expands with the phone's clock and time zone. */
  public static String expand(String text, String botName, String model) {
    return expand(text, botName, model, clock.now(), TimeZone.getDefault());
  }

  public static String expand(String text, String botName, String model, long nowMs, TimeZone tz) {
    if (text == null || text.isEmpty() || text.indexOf("{{") < 0) return text == null ? "" : text;
    Date now = new Date(nowMs);
    Matcher m = VAR.matcher(text);
    StringBuffer out = new StringBuffer();
    while (m.find()) {
      String v = value(m.group(1).toLowerCase(Locale.ROOT), botName, model, now, tz);
      m.appendReplacement(out, Matcher.quoteReplacement(v == null ? m.group() : v));
    }
    m.appendTail(out);
    return out.toString();
  }

  private static String value(String name, String botName, String model, Date now, TimeZone tz) {
    switch (name) {
      case "date":
        return fmt("yyyy-MM-dd", now, tz);
      case "time":
        return fmt("HH:mm", now, tz);
      case "weekday":
        return fmt("EEEE", now, tz);
      case "datetime":
        return fmt("EEEE yyyy-MM-dd HH:mm", now, tz) + " (" + offset(now, tz) + ")";
      case "model":
        return model == null || model.trim().isEmpty() ? DEFAULT_MODEL : model.trim();
      case "bot":
      case "char":
        return botName == null || botName.trim().isEmpty() ? "the bot" : botName.trim();
      default:
        return null;
    }
  }

  private static String fmt(String pattern, Date d, TimeZone tz) {
    SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.ENGLISH);
    f.setTimeZone(tz);
    return f.format(d);
  }

  /** "UTC-05:00": the offset only, never the zone's name. */
  static String offset(Date d, TimeZone tz) {
    int mins = tz.getOffset(d.getTime()) / 60000;
    char sign = mins < 0 ? '-' : '+';
    mins = Math.abs(mins);
    return String.format(Locale.ROOT, "UTC%c%02d:%02d", sign, mins / 60, mins % 60);
  }

  private PromptVars() {}
}
