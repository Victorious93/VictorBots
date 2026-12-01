package com.victorious.bots;

import java.util.List;

/**
 * Pure rules for the home-screen widget, the launcher shortcut, the Quick Settings tile and quick-ask (roadmap item 5).
 *
 * <p>Quick-ask is navigation only: it opens the normal chat screen for a bot with the composer focused. It never carries
 * text, never sends anything and never skips the Gateway, the policy or the confirmation dialogs; sending is the
 * ordinary Send button. The widget shows only the pinned bot's name, never chat text.
 */
public final class QuickAsk {
  private QuickAsk() {}

  /** Intent action handled by MainActivity. Carries no text and no bot id: the target comes from local preferences. */
  public static final String ACTION = "com.victorious.bots.QUICK_ASK";
  /** Optional boolean extra: ignore the pinned bot and show the chooser. */
  public static final String EXTRA_CHOOSE = "choose";
  public static final String PREF_BOT = "quickask.bot", PREF_NAME = "quickask.name";
  public static final int NAME_MAX = 24;
  public static final String NO_BOT_LABEL = "Choose a bot";
  public static final String HINT = "Opens a chat. Nothing is sent from here.";

  /** A bot as the resolver sees it. */
  public static final class Bot {
    public final long id;
    public final String name;

    public Bot(long id, String name) {
      this.id = id;
      this.name = name == null ? "" : name;
    }
  }

  public enum Kind { NO_BOTS, OPEN, CHOOSE }

  public static final class Target {
    public final Kind kind;
    public final long bot;

    Target(Kind kind, long bot) {
      this.kind = kind;
      this.bot = bot;
    }
  }

  /**
   * Decides what quick-ask does. The pinned bot is used only if it still exists under the same name (ids can be reused
   * after a delete or a restore). A single bot needs no chooser.
   */
  public static Target resolve(long pinnedId, String pinnedName, List<Bot> bots, boolean forceChoose) {
    if (bots == null || bots.isEmpty()) return new Target(Kind.NO_BOTS, 0);
    if (!forceChoose && pinnedId > 0) {
      for (Bot b : bots) if (b.id == pinnedId && b.name.equals(pinnedName == null ? "" : pinnedName)) return new Target(Kind.OPEN, b.id);
    }
    if (bots.size() == 1) return new Target(Kind.OPEN, bots.get(0).id);
    return new Target(Kind.CHOOSE, 0);
  }

  /** Reuse the bot's newest direct chat only when it is still empty; otherwise quick-ask starts a fresh conversation. */
  public static boolean reuseChat(long latestChatId, int messageCount) {
    return latestChatId > 0 && messageCount == 0;
  }

  /** What the widget shows for the bot: a short, single-line, control-free name, or the chooser label. */
  public static String widgetLabel(String name) {
    if (name == null) return NO_BOT_LABEL;
    StringBuilder sb = new StringBuilder();
    boolean space = false;
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (Character.isISOControl(c) || Character.isWhitespace(c)) {
        space = sb.length() > 0;
        continue;
      }
      if (space) sb.append(' ');
      space = false;
      sb.append(c);
    }
    String s = sb.toString();
    if (s.isEmpty()) return NO_BOT_LABEL;
    if (s.length() > NAME_MAX) {
      int end = NAME_MAX - 1;
      if (Character.isHighSurrogate(s.charAt(end - 1))) end--;
      s = s.substring(0, end) + "…";
    }
    return s;
  }

  /** True only for the exact action; any other intent opens the app as before. */
  public static boolean isQuickAsk(String action) {
    return ACTION.equals(action);
  }
}
