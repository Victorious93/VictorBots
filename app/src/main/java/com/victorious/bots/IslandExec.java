package com.victorious.bots;

import java.util.*;
import java.util.regex.Pattern;
import org.json.JSONObject;

/**
 * App control inside VictorLaunch's Island work profile, sent through DroidCommand AI (droidcommand-AI
 * {@code IslandExecCapabilities}; VictorLaunch #200). Victorious's split on 24 Dec 2026: VictorBots asks,
 * DroidCommand sends over its pinned VictorLaunch channel, VictorLaunch acts with its profile-owner powers.
 * Island apps only; the owner's personal apps are never reached this way. Gated by the owner's
 * {@link Policy.Tier#ISLAND} switch (off by default) and the per-bot {@link BotAppAccess} switches;
 * DroidCommand asks for Allow, and VictorLaunch asks again for every change.
 */
public final class IslandExec {
  public static final String APPS_LIST = "island.apps.list";
  public static final String APP_SET = "island.app.set";
  public static final String APP_PERMISSION = "island.app.permission";

  public static final List<String> ALL = Collections.unmodifiableList(Arrays.asList(APPS_LIST, APP_SET, APP_PERMISSION));
  static final Set<String> ACTIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("freeze", "unfreeze", "hide", "unhide")));
  static final Set<String> STATES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("granted", "denied", "default")));

  /** Same rule DroidCommand applies ({@code IslandAppParams}). */
  private static final Pattern ANDROID_NAME = Pattern.compile("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$");

  private IslandExec() {}

  public static boolean isKnown(String capability) {
    return capability != null && ALL.contains(capability);
  }

  /** True for the two that change something in Island. */
  public static boolean isChange(String capability) {
    return APP_SET.equals(capability) || APP_PERMISSION.equals(capability);
  }

  /** Throws IllegalArgumentException (nothing is sent) unless the arguments are exactly what the capability takes. */
  static void validateArgs(String capability, JSONObject args) {
    int n = args == null ? 0 : args.length();
    if (APPS_LIST.equals(capability)) {
      if (n > 0) throw new IllegalArgumentException("“" + capability + "” takes no arguments. Nothing was sent.");
      return;
    }
    Object pkg = args == null ? null : args.opt("package");
    boolean pkgOk = pkg instanceof String && ((String) pkg).length() >= 3 && ((String) pkg).length() <= 255
        && ANDROID_NAME.matcher((String) pkg).matches() && !"com.victorious.launch".equals(pkg);
    if (APP_SET.equals(capability)) {
      Object action = args == null ? null : args.opt("action");
      if (n != 2 || !pkgOk || !(action instanceof String) || !ACTIONS.contains(action))
        throw new IllegalArgumentException("“" + capability + "” takes two arguments: package (such as com.example.app) and action "
            + "(freeze, unfreeze, hide or unhide). VictorLaunch itself can't be changed. Nothing was sent.");
      return;
    }
    if (APP_PERMISSION.equals(capability)) {
      Object perm = args == null ? null : args.opt("permission");
      Object state = args == null ? null : args.opt("state");
      if (n != 3 || !pkgOk || !(perm instanceof String) || !ActionGate.RUNTIME_PERMISSIONS.contains(perm)
          || !(state instanceof String) || !STATES.contains(state))
        throw new IllegalArgumentException("“" + capability + "” takes three arguments: package (such as com.example.app), permission "
            + "(a runtime permission such as android.permission.CAMERA) and state (granted, denied or default). Nothing was sent.");
      return;
    }
    throw new IllegalArgumentException("“" + capability + "” is not an Island capability. Nothing was sent.");
  }

  /** What the Send confirmation says the job does, or "" for an unknown capability. */
  public static String describe(String capability, JSONObject args) {
    String pkg = args == null ? "" : args.optString("package", "");
    if (APPS_LIST.equals(capability)) return " It lists the apps inside Island and changes nothing.";
    if (APP_SET.equals(capability)) {
      String action = args == null ? "" : args.optString("action", "");
      return " It asks VictorLaunch to " + action + " app “" + pkg + "” inside Island. VictorLaunch asks you to Allow it on the phone too.";
    }
    if (APP_PERMISSION.equals(capability)) {
      String state = args == null ? "" : args.optString("state", "");
      String verb = "granted".equals(state) ? "grant and lock on" : "denied".equals(state) ? "deny and lock off" : "hand back to the app's own prompt";
      return " It asks VictorLaunch to " + verb + " permission “" + (args == null ? "" : args.optString("permission", "")) + "” for app “" + pkg
          + "” inside Island. VictorLaunch asks you to Allow it on the phone too.";
    }
    return "";
  }
}
