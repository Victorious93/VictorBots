package com.victorious.bots;

import java.util.*;
import java.util.regex.Pattern;
import org.json.*;

/**
 * Frozen v1 capability catalogue and argument validation for Victorious Browser page-read and
 * interactive page-control operations routed through DroidCommand AI via {@link ActionGate}.
 *
 * <p>Read/navigate operations have risk READ_ONLY; click/type/submit have risk REVERSIBLE and
 * require an explicit Approve tap inside Victorious Browser ({@code requires_confirm} -> owner
 * retries with {@code confirmId} and a fresh {@code request_id}). VictorBots never fabricates or
 * auto-confirms a {@code confirmId}, and {@link #PAGE_READ} output is always treated as untrusted
 * outside content ({@link OutsideContent#BROWSER}).
 */
public final class BrowserExec {
  public static final String TAB_LIST = "browser.tab.list";
  public static final String PAGE_READ = "browser.page.read";
  public static final String PAGE_NAVIGATE = "browser.page.navigate";
  public static final String PAGE_SCROLL = "browser.page.scroll";
  public static final String PAGE_BACK = "browser.page.back";
  public static final String PAGE_CLICK = "browser.page.click";
  public static final String PAGE_TYPE = "browser.page.type";
  public static final String PAGE_SUBMIT = "browser.page.submit";

  public static final String UNTRUSTED_PREFIX = "UNTRUSTED_PAGE_CONTENT";
  public static final int MAX_ARGS = 8;
  public static final int MAX_ARG_CHARS = 2000;

  private static final Pattern REF_PATTERN = Pattern.compile("el-[0-9]{1,8}");
  private static final Pattern REQUEST_ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]{8,64}");
  private static final Set<String> SCROLL_DIRECTIONS =
      Collections.unmodifiableSet(new HashSet<>(Arrays.asList("up", "down", "top", "bottom")));

  public static final List<String> READ_AND_NAVIGATE = Collections.unmodifiableList(Arrays.asList(
      TAB_LIST, PAGE_READ, PAGE_NAVIGATE, PAGE_SCROLL, PAGE_BACK));

  public static final List<String> MUTATIONS = Collections.unmodifiableList(Arrays.asList(
      PAGE_CLICK, PAGE_TYPE, PAGE_SUBMIT));

  public static final List<String> ALL = Collections.unmodifiableList(Arrays.asList(
      TAB_LIST, PAGE_READ, PAGE_NAVIGATE, PAGE_SCROLL, PAGE_BACK,
      PAGE_CLICK, PAGE_TYPE, PAGE_SUBMIT));

  private static final Set<String> ALL_SET = Collections.unmodifiableSet(new HashSet<>(ALL));
  private static final Set<String> MUTATION_SET = Collections.unmodifiableSet(new HashSet<>(MUTATIONS));

  private static final Map<String, Set<String>> ALLOWED_ARGS;
  static {
    Map<String, Set<String>> m = new HashMap<>();
    m.put(TAB_LIST, setOf("limit"));
    m.put(PAGE_READ, setOf("tabId", "maxChars", "maxElements"));
    m.put(PAGE_NAVIGATE, setOf("url", "tabId"));
    m.put(PAGE_SCROLL, setOf("direction", "deltaY", "tabId"));
    m.put(PAGE_BACK, setOf("tabId"));
    m.put(PAGE_CLICK, setOf("ref", "tabId", "confirmId"));
    m.put(PAGE_TYPE, setOf("ref", "text", "clear", "tabId", "confirmId"));
    m.put(PAGE_SUBMIT, setOf("ref", "tabId", "confirmId"));
    ALLOWED_ARGS = Collections.unmodifiableMap(m);
  }

  private static Set<String> setOf(String... keys) {
    return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(keys)));
  }

  public static boolean isKnown(String capability) {
    return capability != null && ALL_SET.contains(capability);
  }

  public static boolean isMutation(String capability) {
    return capability != null && MUTATION_SET.contains(capability);
  }

  public static boolean isReadOrNavigate(String capability) {
    return isKnown(capability) && !isMutation(capability);
  }

  public static boolean isUntrustedCapability(String capability) {
    return PAGE_READ.equals(capability);
  }

  /** True when the reply output carries the browser untrusted-page-content framing or flag. */
  public static boolean isUntrustedOutput(String output) {
    if (output == null || output.isEmpty()) return false;
    String trimmed = output.trim();
    if (trimmed.startsWith(UNTRUSTED_PREFIX)) return true;
    if (trimmed.startsWith("{")) {
      try {
        JSONObject o = new JSONObject(trimmed);
        if (o.optBoolean("untrustedContent", false) || o.optBoolean("untrusted_content", false)) return true;
        JSONObject res = o.optJSONObject("result");
        if (res != null && (res.optBoolean("untrustedContent", false) || res.optBoolean("untrusted_content", false))) return true;
      } catch (JSONException ignored) {
      }
    }
    return false;
  }

  public static String label(String capability) {
    if (capability == null) return "Unknown browser action";
    switch (capability) {
      case TAB_LIST: return "browser.tab.list — List open tabs (read-only)";
      case PAGE_READ: return "browser.page.read — Read page text & elements (read-only, untrusted data)";
      case PAGE_NAVIGATE: return "browser.page.navigate — Navigate tab to http/https URL";
      case PAGE_SCROLL: return "browser.page.scroll — Scroll tab";
      case PAGE_BACK: return "browser.page.back — Go back one history entry";
      case PAGE_CLICK: return "browser.page.click — Click page element (requires browser Approve)";
      case PAGE_TYPE: return "browser.page.type — Type into page element (requires browser Approve)";
      case PAGE_SUBMIT: return "browser.page.submit — Submit form element (requires browser Approve)";
      default: return capability;
    }
  }

  /**
   * Validates arguments against the frozen v1 Victorious Browser contract before sending through
   * {@link ActionGate}. Throws {@link IllegalArgumentException} on any unknown key or invalid value.
   */
  public static void validateArgs(String capability, JSONObject args) {
    if (!isKnown(capability)) throw new IllegalArgumentException("Unknown browser capability: " + capability);
    JSONObject a = args == null ? new JSONObject() : args;
    Set<String> allowed = ALLOWED_ARGS.get(capability);
    int count = 0;
    for (Iterator<String> it = a.keys(); it.hasNext(); ) {
      String k = it.next();
      count++;
      if (count > MAX_ARGS) throw new IllegalArgumentException("Too many arguments (max " + MAX_ARGS + ").");
      if (!allowed.contains(k)) throw new IllegalArgumentException("Unexpected argument '" + k + "' for " + capability + ".");
      Object v = a.opt(k);
      if (v instanceof String && ((String) v).length() > MAX_ARG_CHARS)
        throw new IllegalArgumentException("Argument '" + k + "' exceeds " + MAX_ARG_CHARS + " characters.");
    }
    if (a.has("tabId")) requireString(a, "tabId", 1, 128);
    if (a.has("confirmId")) requireString(a, "confirmId", 1, 128);

    switch (capability) {
      case TAB_LIST:
        if (a.has("limit")) requireIntRange(a, "limit", 1, 50);
        break;
      case PAGE_READ:
        if (a.has("maxChars")) requireIntRange(a, "maxChars", 256, 16384);
        if (a.has("maxElements")) requireIntRange(a, "maxElements", 1, 200);
        break;
      case PAGE_NAVIGATE: {
        String url = requireString(a, "url", 8, MAX_ARG_CHARS).trim();
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://"))
          throw new IllegalArgumentException("browser.page.navigate requires an http:// or https:// URL.");
        break;
      }
      case PAGE_SCROLL:
        if (a.has("direction")) {
          String dir = requireString(a, "direction", 1, 16);
          if (!SCROLL_DIRECTIONS.contains(dir))
            throw new IllegalArgumentException("direction must be one of up, down, top, bottom.");
        }
        if (a.has("deltaY")) requireIntRange(a, "deltaY", -4000, 4000);
        break;
      case PAGE_BACK:
        break;
      case PAGE_CLICK:
      case PAGE_SUBMIT:
        requireRef(a);
        break;
      case PAGE_TYPE:
        requireRef(a);
        requireString(a, "text", 0, MAX_ARG_CHARS);
        if (a.has("clear") && !(a.opt("clear") instanceof Boolean))
          throw new IllegalArgumentException("clear must be a boolean.");
        break;
      default:
        throw new IllegalArgumentException("Unknown browser capability: " + capability);
    }
  }

  private static void requireRef(JSONObject a) {
    String ref = requireString(a, "ref", 4, 16);
    if (!REF_PATTERN.matcher(ref).matches())
      throw new IllegalArgumentException("ref must match el-<n> (for example el-1).");
  }

  private static String requireString(JSONObject a, String key, int minLen, int maxLen) {
    if (!a.has(key) || !(a.opt(key) instanceof String))
      throw new IllegalArgumentException("Missing or invalid string argument '" + key + "'.");
    String s = a.optString(key);
    if (s.length() < minLen || s.length() > maxLen)
      throw new IllegalArgumentException("Argument '" + key + "' length must be " + minLen + ".." + maxLen + ".");
    return s;
  }

  private static void requireIntRange(JSONObject a, String key, int min, int max) {
    Object v = a.opt(key);
    if (!(v instanceof Number) || (v instanceof Double) || (v instanceof Float))
      throw new IllegalArgumentException("Argument '" + key + "' must be an integer.");
    long n = ((Number) v).longValue();
    if (n < min || n > max)
      throw new IllegalArgumentException("Argument '" + key + "' must be in " + min + ".." + max + ".");
  }

  /** Prepared owner-triggered retry after approving a {@code requires_confirm} dialog in Victorious Browser. */
  public static final class RetryPlan {
    public final String requestId;
    public final JSONObject args;

    RetryPlan(String requestId, JSONObject args) {
      this.requestId = requestId;
      this.args = args;
    }
  }

  /**
   * Prepares an owner-triggered retry for a job waiting on {@code requires_confirm}.
   *
   * <p>Enforces that: (1) the job is a DCA mutation job in {@link Jobs.State#AWAITING_APPROVAL};
   * (2) {@code confirmId} matches the real confirmation returned by Victorious Browser (never
   * fabricated); (3) the confirmation has not expired; and (4) {@code newRequestId} is a fresh
   * valid request id distinct from the previous request id so DroidCommand does not return the
   * cached {@code requires_confirm} receipt.
   */
  public static RetryPlan prepareConfirmRetry(Jobs jobs, long jobId, String confirmId, String newRequestId, long nowMs) throws JSONException {
    Jobs.Job j = jobs.get(jobId);
    if (j == null) throw new IllegalArgumentException("Job no longer exists.");
    if (!"DCA".equals(j.backend) || !isMutation(j.tool))
      throw new IllegalStateException("Only interactive Victorious Browser jobs support confirmId retry.");
    if (j.state != Jobs.State.AWAITING_APPROVAL)
      throw new IllegalStateException("Job is not awaiting browser confirmation (it is " + j.state.label + ").");
    DcaExecCodec.Confirm stored = DcaExecCodec.parseStoredConfirm(j.result);
    if (stored == null || !stored.isUsable())
      throw new IllegalStateException("No valid browser confirmId is stored on this job.");
    if (confirmId == null || !confirmId.equals(stored.confirmId))
      throw new IllegalArgumentException("confirmId does not match the confirmation returned by Victorious Browser.");
    if (stored.isExpired(nowMs))
      throw new IllegalStateException("This browser confirmation has expired. Start a new job instead.");
    if (newRequestId == null || !REQUEST_ID_PATTERN.matcher(newRequestId).matches())
      throw new IllegalArgumentException("Bad retry request id.");
    if (newRequestId.equals(j.requestId))
      throw new IllegalArgumentException("Retry must use a fresh request_id distinct from the first request.");

    JSONObject nextArgs = new JSONObject(j.args == null || j.args.isEmpty() ? "{}" : j.args);
    nextArgs.put("confirmId", stored.confirmId);
    validateArgs(j.tool, nextArgs);
    jobs.prepareConfirmRetry(jobId, newRequestId, nextArgs);
    return new RetryPlan(newRequestId, nextArgs);
  }

  private BrowserExec() {}
}
