package com.victorious.bots;

/**
 * Victorious Framework: hands one shared draft from the share screen to the chat screen inside this process only.
 * The draft is never put in an intent extra, a file, a preference or the database by this class, so the intent that
 * opens the chat carries no text (the same rule quick-ask follows). It holds one item, expires after two minutes
 * and is cleared by the first {@link #take}. If the process dies before the chat opens, the share is simply gone.
 */
public final class ShareInbox {
  public static final long TTL_MS = 2 * 60 * 1000L;

  public static final class Item {
    public final long bot;
    public final String draft;
    final long at;

    Item(long bot, String draft, long at) {
      this.bot = bot;
      this.draft = draft;
      this.at = at;
    }
  }

  private static Item held;

  /** Replaces whatever was held. A non-positive bot id or an empty draft holds nothing. */
  public static synchronized void put(long bot, String draft, long now) {
    held = bot <= 0 || draft == null || draft.isEmpty() ? null : new Item(bot, draft, now);
  }

  /** Returns the held item once, or null when there is none or it is older than {@link #TTL_MS}. */
  public static synchronized Item take(long now) {
    Item i = held;
    held = null;
    if (i == null || now < i.at || now - i.at > TTL_MS) return null;
    return i;
  }

  public static synchronized void clear() {
    held = null;
  }

  private ShareInbox() {}
}
