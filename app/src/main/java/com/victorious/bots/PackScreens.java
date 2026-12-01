package com.victorious.bots;

import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import java.util.TimeZone;
import org.json.JSONObject;

/**
 * More → Bot packs: official store index, install from a GitHub repository, confirm screen,
 * uninstall. Neon theme via {@link Ui}. English only. Nothing is installed until Install is tapped.
 */
final class PackScreens {
  private final Host h;
  private final Ui ui;
  private final BotApp app;
  private final PackFetch.Transport transport = PackFetch.javaNet();

  private String storeCommit = "";
  private Packs.Index storeIndex;
  private String storeStatus = "";
  private PackFetch.Review review;
  private String repoInput = Packs.STORE_OWNER + "/" + Packs.STORE_REPO;
  private String refInput = "main";
  private String packIdInput = "";

  PackScreens(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
  }

  void render(LinearLayout body) {
    if (review != null) {
      confirm(body);
      return;
    }
    body.addView(ui.text("BOT PACKS", 11, Ui.ACCENT));
    body.addView(ui.heading("Install bots from a repository.", 28));
    body.addView(ui.text(
        "A pack is text instructions (and optional images) only. It cannot include API keys, provider endpoints or executable code, and it does not grant tools or change your policy. VictorBots pins the install to a full Git commit and shows you the source, the digest and the full instructions first. Installed bots start in Approval mode. No GitHub token is stored.",
        13, Ui.MUTED));

    LinearLayout store = ui.card(body);
    store.addView(ui.heading("Official store", 17));
    store.addView(ui.text(
        "Lists packs in "
            + Packs.STORE_OWNER
            + "/"
            + Packs.STORE_REPO
            + (storeCommit.isEmpty() ? "." : " at commit " + storeCommit + "."),
        12, Ui.MUTED));
    if (!storeStatus.isEmpty()) store.addView(ui.text(storeStatus, 12, Ui.WARN));
    store.addView(ui.button(storeIndex == null ? "Load official store" : "Reload official store", this::loadStore, true));
    if (storeIndex != null) {
      if (storeIndex.packs.isEmpty()) store.addView(ui.text("The index lists no packs at this commit.", 12, Ui.MUTED));
      for (Packs.IndexEntry e : storeIndex.packs) {
        LinearLayout c = ui.card(body);
        c.addView(ui.heading(e.name, 17));
        c.addView(ui.text(e.version + " · " + e.license + " · " + e.author + "\n" + e.description, 12, Ui.MUTED));
        c.addView(ui.button("Review…", () -> reviewFromStore(e.id), true));
      }
    }

    LinearLayout from = ui.card(body);
    from.addView(ui.heading("Install from a GitHub repository", 17));
    from.addView(ui.text("Any public github.com repository. Enter owner/name, a branch, tag or full commit SHA, and the pack id.", 12, Ui.MUTED));
    EditText repo = ui.field(from, "Repository", repoInput, false);
    EditText ref = ui.field(from, "Branch, tag or commit SHA", refInput, false);
    EditText pid = ui.field(from, "Pack id", packIdInput, false);
    from.addView(ui.button("Review this pack…", () -> {
      repoInput = repo.getText().toString();
      refInput = ref.getText().toString();
      packIdInput = pid.getText().toString().trim();
      reviewFromRepo(repoInput, refInput, packIdInput);
    }, true));

    body.addView(ui.text("INSTALLED", 11, Ui.ACCENT));
    List<JSONObject> installed = app.db.rows("SELECT * FROM pack_installs ORDER BY installed DESC");
    if (installed.isEmpty()) body.addView(ui.text("No packs installed on this phone yet.", 13, Ui.MUTED));
    for (JSONObject row : installed) installedCard(body, row);
  }

  private void confirm(LinearLayout body) {
    body.addView(ui.text("REVIEW PACK", 11, Ui.ACCENT));
    body.addView(ui.heading("Read this before installing.", 28));
    TextView t = ui.text(review.text(), 13, Ui.FG);
    t.setTextIsSelectable(true);
    LinearLayout c = ui.card(body);
    c.addView(t);
    body.addView(ui.button("Install", this::install, true));
    body.addView(ui.button("Cancel", () -> { review = null; h.refresh(); }, false));
  }

  private void installedCard(LinearLayout body, JSONObject row) {
    long id = row.optLong("id");
    LinearLayout c = ui.card(body);
    c.addView(ui.heading(row.optString("pack_id") + " " + row.optString("pack_version"), 17));
    c.addView(ui.text(
        "From "
            + row.optString("repository")
            + "\nCommit "
            + row.optString("commit_sha")
            + "\nSHA-256 "
            + row.optString("sha256"),
        12, Ui.MUTED));
    List<JSONObject> bots = app.db.rows("SELECT name,pack_bot_id,pack_modified FROM bots WHERE pack_install=? ORDER BY id", id);
    if (!bots.isEmpty()) {
      StringBuilder names = new StringBuilder();
      for (JSONObject b : bots) {
        if (names.length() > 0) names.append(", ");
        names.append(b.optString("name"));
        if (b.optLong("pack_modified") == 1) names.append(" (edited)");
      }
      c.addView(ui.text("Bots: " + names, 12, Ui.FG));
    }
    try {
      Packs.Pack pack = PackInstall.installedPack(app.db, id);
      if (!pack.routineTemplates.isEmpty())
        c.addView(ui.button("Apply a template…", () -> applyTemplate(id, pack), false));
    } catch (Exception ignored) { }
    c.addView(ui.button("Uninstall…", () -> ui.confirm(
        "Uninstall this pack?",
        "Unmodified pack bots that have no chats will be deleted. Edited bots and any bot with a chat stay, and chats are never removed by this button. Routines you have switched on stay too.",
        "Uninstall",
        () -> {
          try {
            PackInstall.uninstall(app.db, id, false);
            ui.info("Pack uninstalled", "The pack is no longer installed.");
            h.refresh();
          } catch (Exception e) {
            h.error(e);
          }
        }), false));
  }

  private void applyTemplate(long installId, Packs.Pack pack) {
    String[] titles = new String[pack.routineTemplates.size()];
    for (int i = 0; i < titles.length; i++) titles[i] = pack.routineTemplates.get(i).title;
    ui.choose("Which template?", titles, w -> {
      Packs.Template t = pack.routineTemplates.get(w);
      List<JSONObject> bots = app.db.rows("SELECT id,name FROM bots ORDER BY id");
      if (bots.isEmpty()) {
        ui.info("No bots", "Install or create a bot first.");
        return;
      }
      String[] names = new String[bots.size()];
      for (int i = 0; i < bots.size(); i++) names[i] = bots.get(i).optString("name");
      ui.choose("Which bot should run it?", names, b -> {
        try {
          long rid = PackInstall.applyTemplate(app.db, installId, t.id, bots.get(b).optLong("id"), TimeZone.getDefault().getID());
          if (rid <= 0) throw new IllegalArgumentException("Could not create the routine.");
          ui.info("Template added", "The routine “" + t.title + "” was created and is off until you switch it on under Routines.");
          h.refresh();
        } catch (Exception e) {
          h.error(e);
        }
      });
    });
  }

  private void loadStore() {
    storeStatus = "Loading…";
    h.refresh();
    app.runAsync(() -> {
      try {
        Packs.Source src = new Packs.Source(Packs.STORE_OWNER, Packs.STORE_REPO);
        String sha = PackFetch.resolveCommit(transport, src, "main");
        Packs.Errors err = Packs.errors();
        Packs.Index index = PackFetch.fetchIndex(transport, src, sha, err);
        h.act().runOnUiThread(() -> {
          if (!err.ok() || index == null) {
            storeStatus = err.ok() ? "The index could not be read." : err.errors.get(0);
            storeIndex = null;
            storeCommit = "";
          } else {
            storeIndex = index;
            storeCommit = sha;
            storeStatus = "";
          }
          h.refresh();
        });
      } catch (Exception e) {
        h.act().runOnUiThread(() -> {
          storeStatus = e.getMessage() == null ? "Could not load the store." : e.getMessage();
          storeIndex = null;
          h.refresh();
        });
      }
    });
  }

  private void reviewFromStore(String packId) {
    if (storeIndex == null || storeCommit.isEmpty()) {
      ui.info("Load the store first", "Load the official store, then review a pack.");
      return;
    }
    startReview(new Packs.Source(Packs.STORE_OWNER, Packs.STORE_REPO), storeCommit, packId, storeIndex);
  }

  private void reviewFromRepo(String repo, String ref, String packId) {
    try {
      Packs.Source src = Packs.parseRepo(repo);
      if (packId.isEmpty()) throw new IllegalArgumentException("Enter the pack id.");
      startReview(src, ref, packId, null);
    } catch (Exception e) {
      h.error(e);
    }
  }

  private void startReview(Packs.Source src, String ref, String packId, Packs.Index index) {
    ui.toast("Fetching pack…");
    app.runAsync(() -> {
      try {
        String sha = PackFetch.resolveCommit(transport, src, ref);
        Packs.Index use = index;
        Packs.Errors err = Packs.errors();
        if (use == null) {
          try {
            use = PackFetch.fetchIndex(transport, src, sha, err);
            if (!err.ok()) {
              err = Packs.errors();
              use = null;
            }
          } catch (Exception ignored) {
            err = Packs.errors();
            use = null;
          }
        }
        Packs.Errors ferr = Packs.errors();
        PackFetch.Review r = PackFetch.fetchPack(transport, src, sha, packId, use, appVersion(), ferr);
        Packs.Errors show = ferr;
        h.act().runOnUiThread(() -> {
          if (r == null || !show.ok()) {
            ui.info("Could not review this pack", show.errors.isEmpty() ? "The pack could not be fetched." : join(show.errors));
          } else {
            review = r;
            h.refresh();
          }
        });
      } catch (Exception e) {
        h.act().runOnUiThread(() -> h.error(e));
      }
    });
  }

  private void install() {
    PackFetch.Review r = review;
    if (r == null) return;
    try {
      PackInstall.Provenance p = new PackInstall.Provenance(r.source, r.commit, r.sha256);
      PackInstall.Result result = PackInstall.apply(app.db, r.manifest, p, appVersion());
      review = null;
      ui.info("Pack installed", result.botIds.size() + " bot" + (result.botIds.size() == 1 ? "" : "s") + " added. They inherit your provider and policy, start in Approval mode, and nothing has been sent.");
      h.refresh();
    } catch (Exception e) {
      h.error(e);
    }
  }

  private String appVersion() {
    try {
      String v = h.act().getPackageManager().getPackageInfo(h.act().getPackageName(), 0).versionName;
      return v == null || v.isEmpty() ? "0.2.0" : v;
    } catch (Exception e) {
      return "0.2.0";
    }
  }

  private static String join(List<String> errors) {
    StringBuilder b = new StringBuilder();
    for (String e : errors) {
      if (b.length() > 0) b.append('\n');
      b.append(e);
    }
    return b.toString();
  }
}
