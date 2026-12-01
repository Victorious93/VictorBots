package com.victorious.bots;

/**
 * Pointer timing for Markdown links. A long-press must open the message menu, never the link
 * confirmation. Pure Java so the rule is unit-tested on the JVM; the platform MovementMethod calls it.
 */
public final class MarkdownClicks {
  /**
   * Whether a pointer-up on a link should confirm-open it. A long-press (already handled, or held
   * for the platform long-press timeout) must not open the address.
   */
  public static boolean openLinkOnUp(long downMs, long upMs, int longPressTimeoutMs, boolean longPressAlreadyHandled) {
    if (longPressAlreadyHandled) return false;
    if (longPressTimeoutMs < 0) return false;
    if (upMs < downMs) return false;
    return (upMs - downMs) < (long) longPressTimeoutMs;
  }

  private MarkdownClicks() {}
}
