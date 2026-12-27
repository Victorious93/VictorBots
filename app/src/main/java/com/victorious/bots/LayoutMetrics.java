package com.victorious.bots;

import java.util.ArrayList;
import java.util.List;

/**
 * Width-class, readable-width and screen-reader summary math for the TalkBack and tablet layout work.
 * Pure Java on purpose (no android imports) so the JVM tests can check every breakpoint directly.
 * All sizes are in dp. Widths come from Configuration.screenWidthDp at the call site.
 */
public final class LayoutMetrics {
  private LayoutMetrics() {}

  public enum WidthClass { COMPACT, MEDIUM, EXPANDED }

  /** Below this width the layout is a single full-width column (phones in portrait). */
  public static final int MEDIUM_MIN_DP = 600;
  /** From this width the main hub can show the list and the open chat side by side. */
  public static final int EXPANDED_MIN_DP = 840;
  /** Readable content column on medium widths. */
  public static final int MEDIUM_MAX_CONTENT_DP = 640;
  /** Readable content column on expanded widths (single-pane utility screens). */
  public static final int EXPANDED_MAX_CONTENT_DP = 760;
  /** The app's existing side padding on phones. */
  public static final int BASE_SIDE_DP = 20;
  /** Smallest touch target for interactive controls. */
  public static final int MIN_TOUCH_DP = 48;
  /** Widest chat bubble on a wide screen, so lines stay readable. */
  public static final int BUBBLE_MAX_DP = 560;
  /** List pane bounds in the two-pane layout. */
  public static final int LIST_PANE_MIN_DP = 300;
  public static final int LIST_PANE_MAX_DP = 380;
  /** Largest width accepted; anything bigger is treated as this (guards overflow). */
  static final int MAX_WIDTH_DP = 20000;

  static int sane(int widthDp) {
    if (widthDp < 0) return 0;
    return Math.min(widthDp, MAX_WIDTH_DP);
  }

  public static WidthClass widthClass(int widthDp) {
    int w = sane(widthDp);
    if (w < MEDIUM_MIN_DP) return WidthClass.COMPACT;
    if (w < EXPANDED_MIN_DP) return WidthClass.MEDIUM;
    return WidthClass.EXPANDED;
  }

  /** True when the bot/team list and the open chat can sit side by side. */
  public static boolean twoPane(int widthDp) {
    return widthClass(widthDp) == WidthClass.EXPANDED;
  }

  /**
   * Maximum width of the readable content column. Compact: the whole width. Medium: at most 640.
   * Expanded: at most 760.
   */
  public static int maxContentWidthDp(int widthDp) {
    int w = sane(widthDp);
    switch (widthClass(w)) {
      case MEDIUM: return Math.min(w, MEDIUM_MAX_CONTENT_DP);
      case EXPANDED: return Math.min(w, EXPANDED_MAX_CONTENT_DP);
      default: return w;
    }
  }

  /**
   * Side padding that centres the readable column. Compact keeps the existing 20 dp, so portrait phones
   * are unchanged. Never below the base padding, never so large that no content fits.
   */
  public static int sidePaddingDp(int widthDp, int baseDp) {
    int w = sane(widthDp);
    int base = Math.max(0, baseDp);
    if (widthClass(w) == WidthClass.COMPACT) return base;
    int extra = (w - maxContentWidthDp(w)) / 2;
    int side = Math.max(base, extra);
    return Math.min(side, Math.max(0, w / 2 - 1));
  }

  public static int sidePaddingDp(int widthDp) {
    return sidePaddingDp(widthDp, BASE_SIDE_DP);
  }

  /** Width actually available to content after the side padding. */
  public static int contentWidthDp(int widthDp) {
    int w = sane(widthDp);
    return Math.max(0, w - 2 * sidePaddingDp(w));
  }

  /**
   * Widest a chat bubble should be inside a pane of paneWidthDp. Compact panes: the full pane.
   * Wider panes: at most 560 dp, and never more than 85% of the pane.
   */
  public static int chatBubbleMaxWidthDp(int paneWidthDp) {
    int w = sane(paneWidthDp);
    if (widthClass(w) == WidthClass.COMPACT) return w;
    int share = w * 85 / 100;
    return Math.max(0, Math.min(w, Math.min(BUBBLE_MAX_DP, share)));
  }

  /** Compare-mode reply columns: 1 on compact, 2 on medium, up to 3 on expanded. */
  public static int compareColumns(int widthDp) {
    switch (widthClass(widthDp)) {
      case MEDIUM: return 2;
      case EXPANDED: return 3;
      default: return 1;
    }
  }

  /** Columns actually used for the given number of reply cards (never more columns than cards, never below 1). */
  public static int compareColumns(int widthDp, int cards) {
    if (cards <= 1) return 1;
    return Math.min(compareColumns(widthDp), cards);
  }

  /** Width of the list pane in the two-pane layout; the whole width when not two-pane. */
  public static int listPaneWidthDp(int widthDp) {
    int w = sane(widthDp);
    if (!twoPane(w)) return w;
    int pane = w * 36 / 100;
    return Math.max(LIST_PANE_MIN_DP, Math.min(LIST_PANE_MAX_DP, pane));
  }

  /** Width left for the detail (chat) pane in the two-pane layout. */
  public static int detailPaneWidthDp(int widthDp) {
    int w = sane(widthDp);
    if (!twoPane(w)) return w;
    return Math.max(0, w - listPaneWidthDp(w) - 2 * BASE_SIDE_DP);
  }

  /** Raises a control size to the 48 dp touch-target floor. */
  public static int touchTargetDp(int sizeDp) {
    return Math.max(MIN_TOUCH_DP, sizeDp);
  }

  /**
   * One spoken summary for a row or card, so a screen reader reads it in one step instead of several.
   * Blank parts are skipped, whitespace is collapsed, duplicates are dropped, and the result is bounded.
   */
  public static String rowSummary(String... parts) {
    List<String> kept = new ArrayList<>();
    if (parts != null) {
      for (String p : parts) {
        if (p == null) continue;
        String t = p.replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) continue;
        while (t.endsWith(".")) t = t.substring(0, t.length() - 1).trim();
        if (t.isEmpty() || kept.contains(t)) continue;
        kept.add(t);
      }
    }
    StringBuilder sb = new StringBuilder();
    for (String k : kept) {
      if (sb.length() > 0) sb.append(". ");
      sb.append(k);
    }
    String s = sb.toString();
    if (s.length() > 400) s = s.substring(0, 399) + "…";
    return s;
  }
}
