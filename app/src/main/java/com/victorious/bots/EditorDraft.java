package com.victorious.bots;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Unsaved state of the bot editor, so it survives the round trip to DroidCommand ("Load models") and
 * activity recreation. Pure Java so the preserve/restore rules are JVM-tested.
 *
 * <p>A draft is plain text plus three choices, each kept as a stable value rather than a spinner position
 * (a provider's row id, the policy word, the DroidCommand model id), and is bounded. Restoring never
 * trusts it: an unknown provider falls back to "inherit", an unknown policy to "inherit the owner's
 * policy", an invalid model id to the DroidCommand default. A draft for another bot never applies.
 * It holds no credentials (the editor has none) and lives only in the saved-instance bundle or the
 * private settings file until the round trip finishes.
 */
public final class EditorDraft {
  public static final int MAX_FIELD = 20_000, MAX_JSON = 120_000;
  /** Allowed per-bot policy values, in the editor's order ("" inherits the owner's policy). */
  public static final String[] POLICIES = {"", "pc_only", "pc_preferred"};

  public final long bot; // 0 = a bot that has not been created yet
  public final String name, description, avatar, instructions, project, model, reasoning, policy, dcaModel;
  /** Raw editor text of the model settings, in {@link ModelSettings.Field} order (blank = provider default). */
  public final String[] sampling;
  public final long profile; // 0 = inherit the default profile

  public EditorDraft(long bot, String name, String description, String avatar, String instructions, String project, long profile, String model, String dcaModel, String policy, String reasoning) {
    this(bot, name, description, avatar, instructions, project, profile, model, dcaModel, policy, reasoning, null);
  }

  public EditorDraft(long bot, String name, String description, String avatar, String instructions, String project, long profile, String model, String dcaModel, String policy, String reasoning, String[] sampling) {
    this.bot = bot;
    int n = ModelSettings.Field.values().length;
    this.sampling = new String[n];
    for (int i = 0; i < n; i++) this.sampling[i] = sampling != null && i < sampling.length && sampling[i] != null ? (sampling[i].length() > 40 ? sampling[i].substring(0, 40) : sampling[i]) : "";
    this.name = clip(name);
    this.description = clip(description);
    this.avatar = clip(avatar);
    this.instructions = clip(instructions);
    this.project = clip(project);
    this.profile = profile < 0 ? 0 : profile;
    this.model = clip(model);
    this.dcaModel = clip(dcaModel);
    this.policy = clip(policy);
    this.reasoning = clip(reasoning);
  }

  private static String clip(String s) {
    if (s == null) return "";
    return s.length() <= MAX_FIELD ? s : s.substring(0, MAX_FIELD);
  }

  public boolean isFor(long botId) {
    return bot == botId;
  }

  /** The policy to show: only a known value survives. */
  public String safePolicy() {
    for (String p : POLICIES) if (p.equals(policy)) return policy;
    return "";
  }

  /** Index into {@link #POLICIES} for the spinner. */
  public int policyIndex() {
    String p = safePolicy();
    for (int i = 0; i < POLICIES.length; i++) if (POLICIES[i].equals(p)) return i;
    return 0;
  }

  /** The DroidCommand model id to keep: valid or empty (the default). */
  public String safeDcaModel() {
    return !dcaModel.isEmpty() && DcaModels.validId(dcaModel) ? dcaModel : "";
  }

  /**
   * Spinner row for the saved provider: 0 = inherit, otherwise 1 + index of the first profile id that
   * still exists. A provider deleted in the meantime falls back to inherit.
   */
  public int providerRow(long[] profileIds) {
    if (profile == 0 || profileIds == null) return 0;
    for (int i = 0; i < profileIds.length; i++) if (profileIds[i] == profile) return i + 1;
    return 0;
  }

  public String toJson() {
    try {
      return new JSONObject().put("v", 1).put("bot", bot).put("name", name).put("description", description).put("avatar", avatar)
          .put("instructions", instructions).put("project", project).put("profile", profile).put("model", model)
          .put("dca_model", dcaModel).put("policy", policy).put("reasoning", reasoning).put("sampling", new org.json.JSONArray(java.util.Arrays.asList(sampling))).toString();
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Null for anything that is not a draft this version wrote (never throws). */
  public static EditorDraft fromJson(String json) {
    if (json == null || json.isEmpty() || json.length() > MAX_JSON) return null;
    try {
      JSONObject o = new JSONObject(json);
      if (o.optInt("v") != 1 || !o.has("bot")) return null;
      return new EditorDraft(o.optLong("bot"), o.optString("name"), o.optString("description"), o.optString("avatar"), o.optString("instructions"),
          o.optString("project"), o.optLong("profile"), o.optString("model"), o.optString("dca_model"), o.optString("policy"), o.optString("reasoning"), samplingFrom(o.optJSONArray("sampling")));
    } catch (JSONException e) {
      return null;
    }
  }

  private static String[] samplingFrom(org.json.JSONArray a) {
    if (a == null) return null;
    String[] s = new String[Math.min(a.length(), ModelSettings.Field.values().length)];
    for (int i = 0; i < s.length; i++) s[i] = a.optString(i, "");
    return s;
  }

  /** The draft for {@code botId}, or null when there is none or it belongs to another bot. */
  public static EditorDraft forBot(String json, long botId) {
    EditorDraft d = fromJson(json);
    return d != null && d.isFor(botId) ? d : null;
  }
}
