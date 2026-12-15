package com.victorious.bots;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Victorious Framework: optional per-bot model settings for the HTTPS OpenAI-compatible path: temperature, top_p,
 * max_tokens, presence_penalty and frequency_penalty. Each one is either set (and then clamped to its range) or
 * left to the provider's default, in which case the field is not sent at all. Stored as a small JSON object in
 * {@code bots.sampling} (schema v10); empty means "all provider defaults". Not secrets, so they are part of the
 * workspace export. DroidCommand's COMPANION_ASSIST contract has no such fields, so they are never sent to it.
 * Pure Java.
 */
public final class ModelSettings {
  /** One setting: JSON/API name, label, range and whether it is a whole number. */
  public enum Field {
    TEMPERATURE("temperature", "Temperature", 0, 2, false),
    TOP_P("top_p", "Top P", 0, 1, false),
    MAX_TOKENS("max_tokens", "Max reply tokens", 1, 200_000, true),
    PRESENCE_PENALTY("presence_penalty", "Presence penalty", -2, 2, false),
    FREQUENCY_PENALTY("frequency_penalty", "Frequency penalty", -2, 2, false);

    public final String key, label;
    public final double min, max;
    public final boolean whole;

    Field(String key, String label, double min, double max, boolean whole) {
      this.key = key;
      this.label = label;
      this.min = min;
      this.max = max;
      this.whole = whole;
    }

    /** "0 to 2", "1 to 200000", "-2 to 2". */
    public String range() {
      return num(min) + " to " + num(max);
    }
  }

  private final Double[] values = new Double[Field.values().length];

  public static final ModelSettings NONE = new ModelSettings();

  /** The value, or null for the provider default. */
  public Double get(Field f) {
    return values[f.ordinal()];
  }

  public boolean isDefault() {
    for (Double v : values) if (v != null) return false;
    return true;
  }

  /** A copy with one value set (clamped and rounded) or cleared (null, NaN or infinite). */
  public ModelSettings with(Field f, Double v) {
    ModelSettings m = new ModelSettings();
    System.arraycopy(values, 0, m.values, 0, values.length);
    m.values[f.ordinal()] = normalize(f, v);
    return m;
  }

  /** Clamps to the range; whole numbers are rounded, the rest kept to two decimals. Null when not finite. */
  public static Double normalize(Field f, Double v) {
    if (v == null || v.isNaN() || v.isInfinite()) return null;
    double c = Math.max(f.min, Math.min(f.max, v));
    if (f.whole) return (double) Math.round(c);
    return BigDecimal.valueOf(c).setScale(2, RoundingMode.HALF_UP).doubleValue();
  }

  /** Reads the stored or exported object. Unknown keys, wrong types and non-finite numbers are ignored; values are clamped. Never throws. */
  public static ModelSettings fromJson(Object stored) {
    JSONObject o = null;
    if (stored instanceof JSONObject) o = (JSONObject) stored;
    else if (stored instanceof String && !((String) stored).trim().isEmpty() && ((String) stored).length() <= 2000) {
      try {
        o = new JSONObject((String) stored);
      } catch (JSONException e) {
        o = null;
      }
    }
    ModelSettings m = new ModelSettings();
    if (o == null) return m;
    for (Field f : Field.values()) {
      Object v = o.opt(f.key);
      if (v instanceof Number) m.values[f.ordinal()] = normalize(f, ((Number) v).doubleValue());
    }
    return m;
  }

  /** Empty string when everything is the provider default; otherwise only the set values. */
  public String toJson() {
    JSONObject o = toObject();
    return o.length() == 0 ? "" : o.toString();
  }

  public JSONObject toObject() {
    JSONObject o = new JSONObject();
    try {
      for (Field f : Field.values()) {
        Double v = get(f);
        if (v == null) continue;
        if (f.whole) o.put(f.key, v.longValue());
        else o.put(f.key, v.doubleValue());
      }
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
    return o;
  }

  /** Adds only the set fields to a /chat/completions request body; a default leaves the field out. */
  public void applyTo(JSONObject request) throws JSONException {
    for (Field f : Field.values()) {
      Double v = get(f);
      if (v == null) continue;
      if (f.whole) request.put(f.key, v.longValue());
      else request.put(f.key, v.doubleValue());
    }
  }

  /** "Provider default", or e.g. "temperature 0.7 · max_tokens 1024". */
  public String summary() {
    if (isDefault()) return "Provider default";
    StringBuilder b = new StringBuilder();
    for (Field f : Field.values()) {
      Double v = get(f);
      if (v == null) continue;
      if (b.length() > 0) b.append(" \u00b7 ");
      b.append(f.key).append(' ').append(num(v));
    }
    return b.toString();
  }

  /** The text for the editor field: blank for the provider default. */
  public String text(Field f) {
    Double v = get(f);
    return v == null ? "" : num(v);
  }

  static String num(double v) {
    if (v == Math.rint(v) && Math.abs(v) < 1e15) return Long.toString((long) v);
    return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
  }

  /** Result of reading the editor fields: the settings plus plain notes about any value that was clamped. */
  public static final class Parsed {
    public final ModelSettings settings;
    public final List<String> notes;

    Parsed(ModelSettings settings, List<String> notes) {
      this.settings = settings;
      this.notes = notes;
    }
  }

  /**
   * Reads the editor text for each field ({@code texts} in {@link Field} order; blank = provider default).
   * A value outside its range is clamped and noted. Text that is not a number throws with a plain message, so
   * nothing is saved.
   */
  public static Parsed parse(String... texts) {
    ModelSettings m = new ModelSettings();
    List<String> notes = new ArrayList<>();
    Field[] fs = Field.values();
    for (int i = 0; i < fs.length; i++) {
      String t = i < texts.length && texts[i] != null ? texts[i].trim() : "";
      if (t.isEmpty()) continue;
      Field f = fs[i];
      double v;
      try {
        String n = t.replace('\u2212', '-').replace(',', '.');
        if (n.length() > 24 || !n.matches("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)")) throw new NumberFormatException();
        v = Double.parseDouble(n);
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException(f.label + " must be a number from " + f.range() + ", or blank for the provider default.");
      }
      Double c = normalize(f, v);
      if (c == null) throw new IllegalArgumentException(f.label + " must be a number from " + f.range() + ", or blank for the provider default.");
      if (c != v) {
        if (v < f.min || v > f.max) notes.add(f.label + " was set to " + num(c) + " (allowed: " + f.range() + ").");
        else if (f.whole) notes.add(f.label + " was rounded to " + num(c) + ".");
      }
      m.values[i] = c;
    }
    return new Parsed(m, notes);
  }

  /** The bot's settings (all defaults for a missing bot). */
  public static ModelSettings forBot(Db db, long botId) {
    if (botId == 0) return NONE;
    JSONObject r = db.one("SELECT sampling FROM bots WHERE id=?", botId);
    return r == null ? NONE : fromJson(r.optString("sampling"));
  }

  @Override
  public String toString() {
    return summary().toLowerCase(Locale.ROOT);
  }
}
