package com.victorious.bots;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.QuoteSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import java.util.List;

/** Turns {@link Markdown} blocks into platform views, using only framework classes and the neon palette. */
public final class MarkdownView {
  /** What the host screen does with taps; the view itself never opens or copies anything. */
  public interface Actions {
    void copy(String text, String what);

    /** Called on tap only; the host must show the exact address and ask before opening it. */
    void openLink(String url, boolean mismatch);

    /** Long-press on reply text (the existing message menu). */
    void longPress();
  }

  private final Ui ui;

  public MarkdownView(Ui ui) {
    this.ui = ui;
  }

  public void render(LinearLayout parent, String body, Actions actions) {
    for (Markdown.Block b : Markdown.parse(body)) {
      switch (b.type) {
        case CODE_BLOCK:
          parent.addView(codeBlock(b, actions));
          break;
        case PARAGRAPH:
        case HEADING:
        case BULLET:
        case NUMBERED:
        case QUOTE:
          parent.addView(textBlock(b, actions));
          break;
        case RULE:
          parent.addView(rule());
          break;
        case TABLE:
          parent.addView(table(b, actions));
          break;
        case MATH:
          parent.addView(mathBlock(b, actions));
          break;
        default:
          throw new IllegalStateException("Unhandled block type " + b.type);
      }
    }
  }

  private TextView textBlock(Markdown.Block b, final Actions actions) {
    TextView t = ui.text("", b.type == Markdown.Type.HEADING ? 18 : 16, b.type == Markdown.Type.QUOTE ? Ui.MUTED : Ui.FG);
    String prefix = b.type == Markdown.Type.BULLET ? (b.task == 0 ? "☐  " : b.task == 1 ? "☑  " : "•  ") : b.type == Markdown.Type.NUMBERED ? b.number + ".  " : "";
    SpannableStringBuilder sb = new SpannableStringBuilder();
    boolean links = append(sb, prefix, b.spans, actions);
    if (b.type == Markdown.Type.BULLET || b.type == Markdown.Type.NUMBERED) {
      int first = ui.dp(6 + 14 * b.depth), rest = ui.dp(6 + 14 * b.depth + 16);
      sb.setSpan(new LeadingMarginSpan.Standard(first, rest), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    if (b.type == Markdown.Type.QUOTE) sb.setSpan(new QuoteSpan(Ui.ACCENT2, ui.dp(3), ui.dp(10)), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    t.setText(sb);
    wire(t, links, actions);
    return t;
  }

  /** Appends styled spans; returns true when any of them is a link. */
  private boolean append(SpannableStringBuilder sb, String prefix, List<Markdown.Span> spans, final Actions actions) {
    sb.append(prefix);
    boolean links = false;
    for (final Markdown.Span s : spans) {
      int start = sb.length();
      sb.append(s.text);
      int end = sb.length();
      if ((s.style & Markdown.BOLD) != 0) sb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      if ((s.style & Markdown.ITALIC) != 0) sb.setSpan(new StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      if ((s.style & Markdown.STRIKE) != 0) sb.setSpan(new StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      if ((s.style & Markdown.MATH) != 0) {
        sb.setSpan(new TypefaceSpan("serif"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      }
      if ((s.style & Markdown.CODE) != 0) {
        sb.setSpan(new TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new BackgroundColorSpan(Ui.SURFACE_HI), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      }
      if (s.isLink()) {
        links = true;
        sb.setSpan(new ClickableSpan() {
          @Override
          public void onClick(View v) {
            actions.openLink(s.url, s.mismatch);
          }

          @Override
          public void updateDrawState(TextPaint ds) {
            ds.setColor(Ui.ACCENT);
            ds.setUnderlineText(true);
          }
        }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      }
    }
    return links;
  }

  /** Long-press opens the message menu; links open only through {@link LinkTouch}. */
  private void wire(TextView t, boolean links, final Actions actions) {
    t.setOnLongClickListener(v -> {
      actions.longPress();
      return true;
    });
    if (links) {
      // Stock LinkMovementMethod treats a long-press on a link as a click (opens the dialog).
      t.setMovementMethod(new LinkTouch(actions));
      t.setHighlightColor(Color.TRANSPARENT);
      t.setLongClickable(true);
    } else {
      t.setTextIsSelectable(true);
    }
  }

  private View rule() {
    View v = new View(ui.c);
    v.setBackgroundColor(Ui.SURFACE_HI);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ui.dp(1));
    lp.setMargins(0, ui.dp(10), 0, ui.dp(10));
    v.setLayoutParams(lp);
    return v;
  }

  /** A pipe table: header in the accent colour, cells aligned as written, scrolls sideways when wide. */
  private View table(Markdown.Block b, final Actions actions) {
    LinearLayout box = ui.column();
    TableLayout tl = new TableLayout(ui.c);
    tl.setBackground(ui.bg(Ui.CARD, 10, Ui.SURFACE_HI));
    tl.setPadding(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2));
    for (int r = 0; r < b.rows.size(); r++) {
      TableRow row = new TableRow(ui.c);
      if (r > 0 && r % 2 == 0) row.setBackgroundColor(Ui.SURFACE_HI);
      List<List<Markdown.Span>> cells = b.rows.get(r);
      for (int c = 0; c < cells.size(); c++) {
        TextView cell = ui.text("", 14, r == 0 ? Ui.ACCENT : Ui.FG);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        boolean links = append(sb, "", cells.get(c), actions);
        if (r == 0) sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        cell.setText(sb);
        cell.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6));
        cell.setMaxWidth(ui.dp(260));
        int al = c < b.align.length ? b.align[c] : Markdown.LEFT;
        cell.setGravity(al == Markdown.RIGHT ? Gravity.END : al == Markdown.CENTER ? Gravity.CENTER_HORIZONTAL : Gravity.START);
        wire(cell, links, actions);
        row.addView(cell);
      }
      tl.addView(row);
    }
    HorizontalScrollView h = new HorizontalScrollView(ui.c);
    h.setHorizontalScrollBarEnabled(true);
    h.addView(tl);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, ui.dp(6), 0, ui.dp(6));
    box.addView(h, lp);
    if (b.moreRows > 0) box.addView(ui.text(b.moreRows + " more row(s) not shown. Copy the reply to see all of it.", 12, Ui.MUTED));
    return box;
  }

  /** Display maths as readable Unicode, with the original LaTeX one tap away. */
  private LinearLayout mathBlock(final Markdown.Block b, final Actions actions) {
    LinearLayout box = ui.column();
    box.setBackground(ui.bg(Ui.CARD, 12, Ui.SURFACE_HI));
    box.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(8));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, ui.dp(6), 0, ui.dp(6));
    box.setLayoutParams(lp);
    TextView m = ui.text("", 18, Ui.FG);
    SpannableStringBuilder sb = new SpannableStringBuilder();
    append(sb, "", b.spans, actions);
    m.setText(sb);
    m.setGravity(Gravity.CENTER_HORIZONTAL);
    m.setTextIsSelectable(true);
    box.addView(m, new LinearLayout.LayoutParams(-1, -2));
    LinearLayout head = ui.row();
    head.addView(ui.text(b.open ? "maths (unfinished)" : "maths", 11, Ui.MUTED), new LinearLayout.LayoutParams(0, -2, 1));
    head.addView(ui.chip("Copy LaTeX", "Copy this formula as LaTeX", () -> actions.copy(b.code, "Formula")));
    box.addView(head);
    return box;
  }

  private LinearLayout codeBlock(final Markdown.Block b, final Actions actions) {
    LinearLayout box = ui.column();
    box.setBackground(ui.bg(Ui.SURFACE_HI, 12));
    box.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(8));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, ui.dp(6), 0, ui.dp(6));
    box.setLayoutParams(lp);
    LinearLayout head = ui.row();
    String label = b.lang.isEmpty() ? "code" : b.lang;
    head.addView(ui.text(label, 11, Ui.MUTED), new LinearLayout.LayoutParams(0, -2, 1));
    head.addView(ui.chip("Copy code", "Copy this code block", () -> actions.copy(b.code, "Code")));
    box.addView(head);
    TextView code = new TextView(ui.c);
    List<Highlight.Token> tokens = Highlight.tokens(b.code, b.lang);
    if (tokens.isEmpty()) code.setText(b.code);
    else {
      SpannableStringBuilder sb = new SpannableStringBuilder(b.code);
      for (Highlight.Token tk : tokens) {
        int color = tk.kind == Highlight.KEYWORD ? Ui.ACCENT : tk.kind == Highlight.STRING ? Ui.ACCENT2 : tk.kind == Highlight.COMMENT ? Ui.MUTED : Ui.WARN;
        sb.setSpan(new ForegroundColorSpan(color), tk.start, tk.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (tk.kind == Highlight.COMMENT) sb.setSpan(new StyleSpan(Typeface.ITALIC), tk.start, tk.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      }
      code.setText(sb);
    }
    code.setTypeface(Typeface.MONOSPACE);
    code.setTextSize(13);
    code.setTextColor(Ui.FG);
    code.setTextIsSelectable(true);
    code.setHorizontallyScrolling(true);
    HorizontalScrollView h = new HorizontalScrollView(ui.c);
    h.setHorizontalScrollBarEnabled(false);
    h.addView(code);
    box.addView(h, new LinearLayout.LayoutParams(-1, -2));
    return box;
  }

  /**
   * Tap opens the link; a long-press (or a pointer held for the platform timeout) opens the
   * message menu and never confirms the address.
   */
  static final class LinkTouch extends LinkMovementMethod {
    private final Actions actions;
    private long downAt;
    private float downX, downY;
    private boolean longPressed;
    private Runnable pending;

    LinkTouch(Actions actions) {
      this.actions = actions;
    }

    @Override
    public boolean onTouchEvent(TextView widget, Spannable buffer, MotionEvent event) {
      int slop = ViewConfiguration.get(widget.getContext()).getScaledTouchSlop();
      int timeout = ViewConfiguration.getLongPressTimeout();
      int action = event.getActionMasked();
      if (action == MotionEvent.ACTION_DOWN) {
        downAt = event.getEventTime();
        downX = event.getX();
        downY = event.getY();
        longPressed = false;
        cancel(widget);
        pending = () -> {
          longPressed = true;
          widget.performLongClick();
        };
        widget.postDelayed(pending, timeout);
        return true;
      }
      if (action == MotionEvent.ACTION_MOVE) {
        if (Math.abs(event.getX() - downX) > slop || Math.abs(event.getY() - downY) > slop) cancel(widget);
        return true;
      }
      if (action == MotionEvent.ACTION_CANCEL) {
        cancel(widget);
        return true;
      }
      if (action == MotionEvent.ACTION_UP) {
        cancel(widget);
        if (!MarkdownClicks.openLinkOnUp(downAt, event.getEventTime(), timeout, longPressed)) return true;
        ClickableSpan[] spans = spansAt(widget, buffer, event);
        if (spans.length > 0) {
          spans[0].onClick(widget);
          return true;
        }
        return true;
      }
      return true;
    }

    private void cancel(TextView widget) {
      if (pending != null) {
        widget.removeCallbacks(pending);
        pending = null;
      }
    }

    private static ClickableSpan[] spansAt(TextView widget, Spannable buffer, MotionEvent event) {
      Layout layout = widget.getLayout();
      if (layout == null) return new ClickableSpan[0];
      int x = (int) event.getX() - widget.getTotalPaddingLeft() + widget.getScrollX();
      int y = (int) event.getY() - widget.getTotalPaddingTop() + widget.getScrollY();
      int line = layout.getLineForVertical(y);
      int off = layout.getOffsetForHorizontal(line, x);
      return buffer.getSpans(off, off, ClickableSpan.class);
    }
  }
}
