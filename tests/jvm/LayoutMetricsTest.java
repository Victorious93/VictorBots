import com.victorious.bots.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** Width classes, readable widths, compare columns, two-pane split and row summaries (pure math; no device run). */
public final class LayoutMetricsTest {
  public static void main(String[] a) throws Exception {
    // breakpoints
    T.eq("0 dp is compact", LayoutMetrics.WidthClass.COMPACT, LayoutMetrics.widthClass(0));
    T.eq("negative width is compact", LayoutMetrics.WidthClass.COMPACT, LayoutMetrics.widthClass(-50));
    T.eq("360 dp phone is compact", LayoutMetrics.WidthClass.COMPACT, LayoutMetrics.widthClass(360));
    T.eq("599 dp is compact", LayoutMetrics.WidthClass.COMPACT, LayoutMetrics.widthClass(599));
    T.eq("600 dp is medium", LayoutMetrics.WidthClass.MEDIUM, LayoutMetrics.widthClass(600));
    T.eq("839 dp is medium", LayoutMetrics.WidthClass.MEDIUM, LayoutMetrics.widthClass(839));
    T.eq("840 dp is expanded", LayoutMetrics.WidthClass.EXPANDED, LayoutMetrics.widthClass(840));
    T.eq("huge width is expanded", LayoutMetrics.WidthClass.EXPANDED, LayoutMetrics.widthClass(Integer.MAX_VALUE));

    // two pane only when expanded
    T.check("no two-pane on phone", !LayoutMetrics.twoPane(411));
    T.check("no two-pane at 839", !LayoutMetrics.twoPane(839));
    T.check("two-pane at 840", LayoutMetrics.twoPane(840));
    T.check("two-pane on 1280 tablet", LayoutMetrics.twoPane(1280));
    T.check("no two-pane for negative", !LayoutMetrics.twoPane(-1));

    // max content width
    T.eq("compact uses full width", 411, LayoutMetrics.maxContentWidthDp(411));
    T.eq("medium capped at 640", 640, LayoutMetrics.maxContentWidthDp(800));
    T.eq("medium below cap keeps width", 600, LayoutMetrics.maxContentWidthDp(600));
    T.eq("expanded capped at 760", 760, LayoutMetrics.maxContentWidthDp(1280));
    T.eq("expanded at 840 capped", 760, LayoutMetrics.maxContentWidthDp(840));
    T.eq("negative max content is 0", 0, LayoutMetrics.maxContentWidthDp(-10));

    // side padding: portrait phones unchanged at 20
    for (int w : new int[] {0, 320, 360, 411, 480, 599}) T.eq("compact side padding stays 20 at " + w, 20, LayoutMetrics.sidePaddingDp(w));
    T.eq("medium 600 keeps base padding", 20, LayoutMetrics.sidePaddingDp(600));
    T.eq("medium 800 centres 640", 80, LayoutMetrics.sidePaddingDp(800));
    T.eq("expanded 1280 centres 760", 260, LayoutMetrics.sidePaddingDp(1280));
    T.eq("expanded 840 centres 760", 40, LayoutMetrics.sidePaddingDp(840));
    for (int w = 0; w <= 3000; w += 7) {
      int side = LayoutMetrics.sidePaddingDp(w);
      T.check("side padding never below 20 at " + w, side >= 20 || w < 40);
      T.check("content fits at " + w, LayoutMetrics.contentWidthDp(w) >= 0);
      if (w >= 600) T.check("wide content never wider than its cap at " + w, LayoutMetrics.contentWidthDp(w) <= LayoutMetrics.maxContentWidthDp(w) + 1);
    }
    T.eq("custom base kept on compact", 12, LayoutMetrics.sidePaddingDp(400, 12));
    T.eq("negative base treated as 0", 0, LayoutMetrics.sidePaddingDp(400, -5));

    // chat bubbles
    T.eq("compact bubble uses the pane", 360, LayoutMetrics.chatBubbleMaxWidthDp(360));
    T.eq("zero pane bubble", 0, LayoutMetrics.chatBubbleMaxWidthDp(0));
    T.eq("negative pane bubble", 0, LayoutMetrics.chatBubbleMaxWidthDp(-3));
    T.check("medium bubble narrower than pane", LayoutMetrics.chatBubbleMaxWidthDp(700) < 700);
    T.eq("medium bubble is 85 percent, capped at 560", 560, LayoutMetrics.chatBubbleMaxWidthDp(700));
    T.eq("medium bubble below the cap is 85 percent", 527, LayoutMetrics.chatBubbleMaxWidthDp(620));
    T.eq("wide bubble capped at 560", 560, LayoutMetrics.chatBubbleMaxWidthDp(1200));
    T.eq("huge bubble capped at 560", 560, LayoutMetrics.chatBubbleMaxWidthDp(Integer.MAX_VALUE));
    for (int w = 0; w <= 3000; w += 11) T.check("bubble never wider than pane " + w, LayoutMetrics.chatBubbleMaxWidthDp(w) <= w);

    // compare columns
    T.eq("compact compare stacked", 1, LayoutMetrics.compareColumns(411));
    T.eq("599 compare stacked", 1, LayoutMetrics.compareColumns(599));
    T.eq("medium compare 2 columns", 2, LayoutMetrics.compareColumns(600));
    T.eq("expanded compare 3 columns", 3, LayoutMetrics.compareColumns(840));
    T.eq("3 cards on medium use 2 columns", 2, LayoutMetrics.compareColumns(700, 3));
    T.eq("2 cards on expanded use 2 columns", 2, LayoutMetrics.compareColumns(1000, 2));
    T.eq("3 cards on expanded use 3 columns", 3, LayoutMetrics.compareColumns(1000, 3));
    T.eq("3 cards on phone stay stacked", 1, LayoutMetrics.compareColumns(400, 3));
    T.eq("1 card is 1 column", 1, LayoutMetrics.compareColumns(1000, 1));
    T.eq("0 cards is 1 column", 1, LayoutMetrics.compareColumns(1000, 0));

    // panes
    T.eq("list pane is full width when not split", 700, LayoutMetrics.listPaneWidthDp(700));
    T.eq("list pane at 840 respects minimum", 302, LayoutMetrics.listPaneWidthDp(840));
    T.eq("list pane capped at 380", 380, LayoutMetrics.listPaneWidthDp(1600));
    for (int w = 840; w <= 3000; w += 13) {
      int list = LayoutMetrics.listPaneWidthDp(w);
      int detail = LayoutMetrics.detailPaneWidthDp(w);
      T.check("list pane within bounds at " + w, list >= LayoutMetrics.LIST_PANE_MIN_DP && list <= LayoutMetrics.LIST_PANE_MAX_DP);
      T.check("detail pane wider than list pane at " + w, detail > list);
      T.check("panes fit at " + w, list + detail <= w);
    }
    T.eq("detail pane full width when not split", 500, LayoutMetrics.detailPaneWidthDp(500));

    // touch targets
    T.eq("36 dp chip raised to 48", 48, LayoutMetrics.touchTargetDp(36));
    T.eq("44 dp icon raised to 48", 48, LayoutMetrics.touchTargetDp(44));
    T.eq("60 dp stays 60", 60, LayoutMetrics.touchTargetDp(60));

    // row summaries
    T.eq("summary joins parts", "Chief. Ready. Opens", LayoutMetrics.rowSummary("Chief", "Ready", "Opens"));
    T.eq("summary skips blanks and nulls", "Chief. Ready", LayoutMetrics.rowSummary("Chief", null, "  ", "Ready."));
    T.eq("summary collapses whitespace", "A bot for every big idea", LayoutMetrics.rowSummary("A bot for every\nbig idea"));
    T.eq("summary drops duplicates", "Open. Jobs", LayoutMetrics.rowSummary("Open", "Open", "Jobs"));
    T.eq("empty summary", "", LayoutMetrics.rowSummary());
    T.eq("null array summary", "", LayoutMetrics.rowSummary((String[]) null));
    T.check("summary bounded", LayoutMetrics.rowSummary(new String(new char[900]).replace('\0', 'x')).length() <= 400);

    // pure Java
    String src = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/victorious/bots/LayoutMetrics.java")), StandardCharsets.UTF_8);
    T.check("LayoutMetrics has no android import", !src.contains("import android"));
    T.done();
  }
}
