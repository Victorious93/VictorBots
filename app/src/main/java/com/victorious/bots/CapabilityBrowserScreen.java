package com.victorious.bots;

import android.text.InputType;
import android.widget.*;
import java.util.*;

/**
 * More → Capability browser: a read-only, searchable inventory of what VictorBots can and cannot ask
 * for right now. It only reads saved state through {@link CapabilityBrowser}; it has no switches,
 * sends nothing, and never contacts DroidCommand, a PC, a provider or an MCP server.
 */
final class CapabilityBrowserScreen {
  private final Host h;
  private final Ui ui;
  private final BotApp app;

  private String query = "";
  private String source = "";
  private CapabilityBrowser.Filter filter = CapabilityBrowser.Filter.ALL;
  private long botId = 0;

  CapabilityBrowserScreen(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
  }

  void render(LinearLayout body) {
    long now = System.currentTimeMillis();
    if (botId > 0 && app.db.count("SELECT COUNT(*) n FROM bots WHERE id=?", botId) == 0) botId = 0;
    List<CapabilityBrowser.Entry> all = CapabilityBrowser.inventory(app.db, app.kv, app.profiles, app.gate, botId, now);

    body.addView(ui.text("CAPABILITY BROWSER", 11, Ui.ACCENT));
    body.addView(ui.heading("What can be asked for, and what is off.", 26));
    LinearLayout intro = ui.card(body);
    intro.addView(ui.text("Read-only. This screen never turns a switch on, never sends a request and never contacts DroidCommand, your PC, a provider or an MCP server. It shows what is saved on this phone.", 13, Ui.MUTED));
    intro.addView(ui.text("“Ready” means VictorBots would hand the request on under the current switches. DroidCommand still asks you to Allow every action, and some actions ask again in the target app.", 12, Ui.MUTED));
    intro.addView(ui.text("Configured = what you set up or switched on. Discovered / tested = what DroidCommand reported or a test you ran recorded. Not yet verified = nothing saved says either way.", 12, Ui.MUTED));

    // Bot view
    LinearLayout who = ui.card(body);
    who.addView(ui.text("VIEW", 10, Ui.ACCENT));
    who.addView(ui.text(botId > 0
        ? "Effective access for “" + CapabilityBrowser.botName(app.db, botId) + "”: global tier switch AND this bot's app switch AND this bot's task switch."
        : "Global view: the owner's tier switches and what DroidCommand reported.", 13, Ui.FG));
    who.addView(ui.button("Show access for a bot…", this::pickBot, false));
    if (botId > 0) who.addView(ui.button("Back to global view", () -> { botId = 0; h.refresh(); }, false));

    // Search and filters
    LinearLayout f = ui.card(body);
    f.addView(ui.text("SEARCH AND FILTER", 10, Ui.ACCENT));
    EditText q = ui.field(f, "Search capabilities", query, false);
    q.setInputType(InputType.TYPE_CLASS_TEXT);
    f.addView(ui.button("Search", () -> { query = q.getText().toString(); h.refresh(); }, false));
    if (!query.isEmpty()) f.addView(ui.button("Clear search", () -> { query = ""; h.refresh(); }, false));
    LinearLayout chips = ui.row();
    for (CapabilityBrowser.Filter x : CapabilityBrowser.Filter.values()) {
      final CapabilityBrowser.Filter pick = x;
      chips.addView(ui.chip((x == filter ? "● " : "") + x.label, "Show " + x.label.toLowerCase(Locale.ROOT) + " capabilities", () -> { filter = pick; h.refresh(); }));
    }
    f.addView(chips);
    f.addView(ui.text("Off shows only capabilities that are switched off. Unavailable and not-sent ones are listed under All.", 11, Ui.MUTED));
    f.addView(ui.button(source.isEmpty() ? "Source: all sources" : "Source: " + source, () -> pickSource(all), false));

    List<CapabilityBrowser.Entry> shown = CapabilityBrowser.filter(all, query, source, filter);
    TextView counts = ui.text(shown.size() + " of " + all.size() + " shown · " + CapabilityBrowser.count(all, CapabilityBrowser.Status.READY) + " ready · "
        + CapabilityBrowser.count(all, CapabilityBrowser.Status.OFF) + " off", 12, Ui.MUTED);
    ui.live(counts); // announces the new result count after a search or filter change
    body.addView(counts);
    if (shown.isEmpty()) body.addView(ui.text("Nothing matches. Try another search, source or filter.", 13, Ui.MUTED));

    String group = null;
    for (CapabilityBrowser.Entry e : shown) {
      if (!e.group.equals(group)) {
        group = e.group;
        body.addView(ui.text(group.toUpperCase(Locale.ROOT), 11, Ui.ACCENT));
      }
      LinearLayout c = ui.card(body);
      c.addView(ui.text(e.source, 10, Ui.ACCENT2));
      c.addView(ui.heading(e.name, 16));
      if (!e.name.equals(e.id)) c.addView(ui.text(e.id, 11, Ui.MUTED));
      int col = e.status == CapabilityBrowser.Status.READY ? Ui.ACCENT
          : e.status == CapabilityBrowser.Status.OFF || e.status == CapabilityBrowser.Status.UNAVAILABLE ? Ui.WARN : Ui.MUTED;
      c.addView(ui.text("Status: " + e.status.label, 13, col));
      c.addView(ui.text("Risk: " + e.risk, 12, Ui.MUTED));
      c.addView(ui.text(e.tierState, 12, Ui.MUTED));
      c.addView(ui.text(e.verification, 12, Ui.MUTED));
      c.addView(ui.text(e.why, 12, Ui.FG));
      ui.combineRow(c, LayoutMetrics.rowSummary(e.name, e.source, e.name.equals(e.id) ? "" : e.id, "Status: " + e.status.label, "Risk: " + e.risk, e.tierState, e.verification, e.why), null);
    }
    body.addView(ui.text("To change anything, use More → Capability tiers or a bot's editor → App & task access. This screen only shows.", 11, Ui.MUTED));
  }

  private void pickBot() {
    List<CapabilityBrowser.Bot> bots = CapabilityBrowser.bots(app.db);
    if (bots.isEmpty()) {
      ui.info("No bots", "Create a bot first.");
      return;
    }
    String[] names = new String[bots.size()];
    for (int i = 0; i < names.length; i++) names[i] = bots.get(i).name;
    ui.choose("Show access for which bot?", names, w -> {
      botId = bots.get(w).id;
      h.refresh();
    });
  }

  private void pickSource(List<CapabilityBrowser.Entry> all) {
    List<String> srcs = CapabilityBrowser.sources(all);
    String[] items = new String[srcs.size() + 1];
    items[0] = "All sources";
    for (int i = 0; i < srcs.size(); i++) items[i + 1] = srcs.get(i);
    ui.choose("Show which source?", items, w -> {
      source = w == 0 ? "" : items[w];
      h.refresh();
    });
  }
}
