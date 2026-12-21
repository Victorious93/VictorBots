package com.victorious.bots;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import org.json.JSONObject;

/**
 * More → Bot packs: official store index, install from a GitHub repository, confirm screen,
 * uninstall, and per bot Clone / Build on / Edit / Publish as PR ({@link PackLineage}). Neon theme
 * via {@link Ui}. English only. Nothing is installed until Install is tapped. Publishing opens
 * GitHub in the browser; the app sends nothing and stores no GitHub token.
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
  /** Bot shown on the Clone / Edit / Publish screen, or 0. */
  private long botView;
  /** Exported pack.json waiting on the Publish screen, or null. */
  private String publishJson;
  private String publishId = "";
  private PackLineage.Bundle publishBundle;
  private AvatarFiles avatarFiles;

  PackScreens(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
    this.avatarFiles = new AvatarFiles(h.act());
  }

  void render(LinearLayout body) {
    if (review != null) {
      confirm(body);
      return;
    }
    if (publishJson != null) {
      publishScreen(body);
      return;
    }
    if (botView != 0) {
      if (app.db.one("SELECT id FROM bots WHERE id=?", botView) != null) {
        botScreen(body);
        return;
      }
      botView = 0;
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

    LinearLayout card = ui.card(body);
    card.addView(ui.heading("Import a character card", 17));
    card.addView(ui.text("Character Card V1, V2 or V3 from a .json or .png file, or pasted JSON. You review every field before the bot is created.", 12, Ui.MUTED));
    card.addView(ui.button("Import character card…", () -> h.go("More", "cards", 0), false));

    LinearLayout mine = ui.card(body);
    mine.addView(ui.heading("Clone, edit or publish a bot", 17));
    mine.addView(ui.text("Copy a bot to change it safely, build a new bot on it, or share it as a pack. Publishing opens GitHub in your browser so you can propose it to the store as a pull request.", 12, Ui.MUTED));
    mine.addView(ui.button("Choose a bot…", () -> pickBot("Which bot?", app.db.rows("SELECT id,name FROM bots ORDER BY id")), false));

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
    boolean anyAvatar = false;
    for (Packs.Bot b : review.pack.bots) if (review.avatarFor(b) != null) anyAvatar = true;
    if (anyAvatar) {
      LinearLayout av = ui.card(body);
      av.addView(ui.text("AVATARS (checked: PNG, size, digest)", 11, Ui.ACCENT));
      for (Packs.Bot b : review.pack.bots) {
        byte[] img = review.avatarFor(b);
        if (img == null) continue;
        Bitmap bmp = BitmapFactory.decodeByteArray(img, 0, img.length);
        if (bmp == null) continue;
        LinearLayout row = new LinearLayout(h.act());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        ImageView iv = new ImageView(h.act());
        iv.setImageBitmap(bmp);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(ui.bg(Ui.SURFACE_HI, 14, Ui.ACCENT));
        iv.setClipToOutline(true);
        iv.setContentDescription(b.name + " avatar");
        row.addView(iv, new LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)));
        TextView label = ui.text("  " + b.name, 14, Ui.FG);
        row.addView(label);
        av.addView(row);
      }
    }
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
      c.addView(ui.button("Clone, edit or publish a bot…", () -> pickBot("Which bot from this pack?", app.db.rows("SELECT id,name FROM bots WHERE pack_install=? ORDER BY id", id)), false));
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
            PackInstall.uninstall(app.db, id, false, avatarFiles, app.kv);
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

  // ---------------------------------------------------------------- clone / edit / publish

  private void pickBot(String title, List<JSONObject> bots) {
    if (bots.isEmpty()) {
      ui.info("No bots", "Install a pack or create a bot first.");
      return;
    }
    String[] names = new String[bots.size()];
    for (int i = 0; i < names.length; i++) names[i] = bots.get(i).optString("name");
    ui.choose(title, names, w -> {
      botView = bots.get(w).optLong("id");
      h.refresh();
    });
  }

  private void botScreen(LinearLayout body) {
    JSONObject b = app.db.one("SELECT * FROM bots WHERE id=?", botView);
    PackLineage.Lineage l = PackLineage.of(app.db, botView);
    body.addView(ui.text("PACK BOT", 11, Ui.ACCENT));
    body.addView(ui.heading("Clone, edit or publish", 28));
    LinearLayout c = ui.card(body);
    c.addView(ui.heading(b.optString("avatar", "✦") + "  " + b.optString("name"), 17));
    if (!b.optString("description").isEmpty()) c.addView(ui.text(b.optString("description"), 12, Ui.MUTED));
    c.addView(ui.text(l == null ? "Not from a pack. Publishing it makes a new pack." : l.describe(), 12, l == null ? Ui.MUTED : Ui.FG));

    body.addView(ui.text("Clone makes an independent copy with a new id that remembers which pack it came from. Uninstalling the pack never removes a copy. Chats, memories, connectors, the project and the avatar image are not copied.", 12, Ui.MUTED));
    body.addView(ui.button("Clone", () -> copy(PackLineage.KIND_CLONE), true));
    body.addView(ui.text("Build on starts a new bot from this one and opens it for editing. When you publish it, the pack names this one as its parent.", 12, Ui.MUTED));
    body.addView(ui.button("Build on", () -> copy(PackLineage.KIND_BUILD_ON), false));
    body.addView(ui.text(b.optLong("pack_install") != 0
        ? "Edit changes this bot. It then counts as edited, so uninstalling the pack keeps it."
        : "Edit changes this bot's name, description, symbol, role hint and instructions.", 12, Ui.MUTED));
    body.addView(ui.button("Edit", () -> edit(botView), false));
    body.addView(ui.text("Publish as PR exports a pack.json (one to eight bots) and opens GitHub in your browser, where you can fork the store and open a pull request. VictorBots sends nothing and stores no GitHub token.", 12, Ui.MUTED));
    body.addView(ui.button("Publish as PR…", () -> publishPick(botView), false));
    body.addView(ui.button("Back to Bot packs", () -> { botView = 0; h.refresh(); }, false));
  }

  private void copy(String kind) {
    try {
      long id = PackLineage.copy(app.db, botView, kind);
      botView = id;
      h.refresh();
      if (PackLineage.KIND_BUILD_ON.equals(kind)) edit(id);
      else ui.toast("Cloned. You are now looking at the copy.");
    } catch (Exception e) {
      h.error(e);
    }
  }

  private void edit(long id) {
    JSONObject b = app.db.one("SELECT * FROM bots WHERE id=?", id);
    if (b == null) return;
    LinearLayout form = ui.column();
    form.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    EditText name = ui.field(form, "Name", b.optString("name"), false);
    EditText description = ui.field(form, "Description", b.optString("description"), false);
    EditText symbol = ui.field(form, "Avatar symbol", b.optString("avatar", "✦"), false);
    EditText hint = ui.field(form, "Role hint (words that help pick this bot)", b.optString("role_hint"), false);
    EditText instructions = ui.field(form, "Instructions", b.optString("instructions"), true);
    instructions.setMinLines(6);
    ui.form("Edit bot", form, "Save", () -> {
      PackLineage.edit(app.db, id, name.getText().toString(), description.getText().toString(), instructions.getText().toString(), symbol.getText().toString(), hint.getText().toString());
      h.refresh();
      return true;
    }, null);
  }

  /** First step of Publish as PR: choose 1 to 8 bots for the pack. The bot you came from is ticked. */
  private void publishPick(long current) {
    List<JSONObject> all = app.db.rows("SELECT id,name FROM bots ORDER BY id");
    LinearLayout form = ui.column();
    form.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    form.addView(ui.text("Choose which bots go into the pack: 1 to " + Packs.MAX_BOTS + ". Nothing is shared yet; the next step lets you choose extras per bot.", 12, Ui.MUTED));
    List<CheckBox> boxes = new ArrayList<>();
    for (JSONObject b : all) {
      CheckBox cb = check(form, b.optString("name"));
      cb.setChecked(b.optLong("id") == current);
      boxes.add(cb);
    }
    ui.form("Choose bots to publish", form, "Continue", () -> {
      List<Long> ids = new ArrayList<>();
      for (int i = 0; i < boxes.size(); i++) if (boxes.get(i).isChecked()) ids.add(all.get(i).optLong("id"));
      List<Long> checked = PackLineage.checkSelection(app.db, ids);
      publishForm(checked);
      return true;
    }, null);
  }

  private void publishForm(List<Long> ids) {
    PackLineage.Meta m;
    List<PackLineage.Candidates> cands = new ArrayList<>();
    try {
      m = PackLineage.suggestMeta(app.db, ids);
      for (long id : ids) cands.add(PackLineage.candidates(app.db, id, avatarFiles));
    } catch (Exception e) {
      h.error(e);
      return;
    }
    LinearLayout form = ui.column();
    form.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
    form.addView(ui.text("Each bot's name, description, symbol, role hint and instructions always go into the pack. Your providers, models, policy, project, memories and chats never do. Tick anything else you want to include; nothing extra is included unless you tick it.", 12, Ui.MUTED));
    EditText pid = ui.field(form, "Pack id (kebab-case, becomes the folder name)", m.id, false);
    EditText pname = ui.field(form, "Pack name", m.name, false);
    EditText pdesc = ui.field(form, "Pack description", m.description, false);
    EditText pver = ui.field(form, "Version (MAJOR.MINOR.PATCH)", m.version, false);
    EditText pauthor = ui.field(form, "Author (your name or GitHub user name)", m.author, false);
    pauthor.setHint("Your name or GitHub user name");
    EditText plicense = ui.field(form, "License (SPDX id, for example MIT or Apache-2.0)", m.license, false);

    List<CheckBox> avatarBoxes = new ArrayList<>();
    List<Long> avatarBots = new ArrayList<>();
    List<CheckBox> routineBoxes = new ArrayList<>();
    List<PackLineage.Candidate> routines = new ArrayList<>();
    List<CheckBox> styleBoxes = new ArrayList<>();
    List<PackLineage.Candidate> styles = new ArrayList<>();
    for (int k = 0; k < ids.size(); k++) {
      long id = ids.get(k);
      PackLineage.Candidates cand = cands.get(k);
      JSONObject b = app.db.one("SELECT name FROM bots WHERE id=?", id);
      form.addView(ui.text("ALSO INCLUDE FOR " + b.optString("name").toUpperCase(java.util.Locale.ROOT), 11, Ui.ACCENT));
      if (cand.hasAvatar && cand.avatarProblem == null) {
        avatarBoxes.add(check(form, "Avatar image (PNG, shrunk to at most 512 px and 256 KB, with its SHA-256)"));
        avatarBots.add(id);
      } else if (cand.hasAvatar) {
        form.addView(ui.text("Avatar image: cannot be included (" + cand.avatarProblem + "). The symbol is included instead.", 12, Ui.MUTED));
      } else {
        form.addView(ui.text("Avatar image: this bot has none; only its symbol is included.", 12, Ui.MUTED));
      }
      for (PackLineage.Candidate c : cand.routines) {
        if (c.exportable()) {
          routineBoxes.add(check(form, "Routine template: " + c.label));
          routines.add(c);
        } else form.addView(ui.text("Routine “" + c.label + "”: cannot be included (" + c.problem + ").", 12, Ui.MUTED));
      }
      for (PackLineage.Candidate c : cand.styles) {
        if (c.exportable()) {
          styleBoxes.add(check(form, "Writing style: " + c.label));
          styles.add(c);
        } else form.addView(ui.text("Writing style “" + c.label + "”: cannot be included (" + c.problem + ").", 12, Ui.MUTED));
      }
    }
    if (!routines.isEmpty())
      form.addView(ui.text("Routines are published as templates only: title, instruction and a daily or weekly time. They arrive switched off, with no time zone, run history, tool or arguments.", 12, Ui.MUTED));
    if (!styles.isEmpty())
      form.addView(ui.text("Writing styles keep only the name and short examples without links, emails or numbers. No contacts.", 12, Ui.MUTED));
    ui.form("Publish as PR", form, "Export", () -> {
      PackLineage.Meta meta = new PackLineage.Meta(pid.getText().toString(), pname.getText().toString(), pdesc.getText().toString(),
          pver.getText().toString(), pauthor.getText().toString(), plicense.getText().toString());
      Set<Long> avs = new LinkedHashSet<>();
      for (int i = 0; i < avatarBoxes.size(); i++) if (avatarBoxes.get(i).isChecked()) avs.add(avatarBots.get(i));
      Set<Long> rids = new LinkedHashSet<>();
      for (int i = 0; i < routines.size(); i++) if (routineBoxes.get(i).isChecked()) rids.add(routines.get(i).id);
      Set<Long> sids = new LinkedHashSet<>();
      for (int i = 0; i < styles.size(); i++) if (styleBoxes.get(i).isChecked()) sids.add(styles.get(i).id);
      PackLineage.Bundle bundle = PackLineage.exportBundle(app.db, ids, meta, PackLineage.Options.perBot(avs, rids, sids), avatarFiles);
      publishBundle = bundle;
      publishJson = bundle.packJson;
      publishId = meta.id;
      h.refresh();
      return true;
    }, null);
  }

  private CheckBox check(LinearLayout parent, String label) {
    CheckBox cb = new CheckBox(h.act());
    cb.setText(label);
    cb.setTextColor(Ui.FG);
    cb.setChecked(false);
    parent.addView(cb);
    return cb;
  }

  private void publishScreen(LinearLayout body) {
    PackLineage.Bundle bundle = publishBundle;
    String url = PackLineage.newFileUrl(publishId, publishJson);
    boolean pre = PackLineage.prefilled(url);
    boolean hasImages = bundle != null && !bundle.files.isEmpty();
    String entry = PackLineage.indexEntry(publishJson, bundle == null ? null : bundle.files);
    body.addView(ui.text("PUBLISH AS PR", 11, Ui.ACCENT));
    body.addView(ui.heading("Propose this pack on GitHub.", 28));
    LinearLayout inc = ui.card(body);
    inc.addView(ui.text("INCLUDED", 11, Ui.ACCENT));
    StringBuilder what = new StringBuilder("• pack.json (checked with the app's pack validator)");
    if (bundle != null) {
      for (String f : bundle.files.keySet()) what.append("\n• ").append(f).append(" (avatar PNG, ").append(bundle.files.get(f).length).append(" bytes)");
      what.append("\n• ").append(bundle.routines).append(" routine template").append(bundle.routines == 1 ? "" : "s").append(" (off until applied)");
      what.append("\n• ").append(bundle.styles).append(" writing style").append(bundle.styles == 1 ? "" : "s");
    }
    inc.addView(ui.text(what.toString(), 13, Ui.FG));
    if (bundle != null) for (String n : bundle.notes) inc.addView(ui.text("Note: " + n, 12, Ui.WARN));
    LinearLayout c = ui.card(body);
    c.addView(ui.text(PackLineage.steps(publishId, pre, hasImages ? new ArrayList<>(bundle.files.keySet()) : null), 13, Ui.FG));
    body.addView(ui.button("Copy pack.json", () -> copyText("pack.json", publishJson), true));
    if (hasImages) {
      for (java.util.Map.Entry<String, byte[]> f : bundle.files.entrySet())
        body.addView(ui.button("Save " + f.getKey() + "…", () -> saveFile(f.getValue(), f.getKey()), true));
      body.addView(ui.button("Open the GitHub upload page", () -> openBrowser(PackLineage.uploadUrl(publishId)), true));
    }
    body.addView(ui.button("Open GitHub", () -> openBrowser(url), !hasImages));
    body.addView(ui.button("Open the fork page instead", () -> openBrowser(PackLineage.forkUrl()), false));
    body.addView(ui.text("PACK.JSON", 11, Ui.ACCENT));
    LinearLayout j = ui.card(body);
    TextView jt = ui.text(publishJson, 12, Ui.FG);
    jt.setTextIsSelectable(true);
    jt.setTypeface(android.graphics.Typeface.MONOSPACE);
    j.addView(jt);
    body.addView(ui.text("INDEX.JSON ENTRY", 11, Ui.ACCENT));
    LinearLayout ie = ui.card(body);
    TextView et = ui.text(entry, 12, Ui.FG);
    et.setTextIsSelectable(true);
    et.setTypeface(android.graphics.Typeface.MONOSPACE);
    ie.addView(et);
    ie.addView(ui.text("The SHA-256 values are of the exact files above. If GitHub changes line endings, a maintainer can refresh them with scripts/validate.py --update-digests.", 12, Ui.MUTED));
    body.addView(ui.button("Copy index.json entry", () -> copyText("index.json entry", entry), false));
    body.addView(ui.button("Done", () -> { publishJson = null; publishBundle = null; h.refresh(); }, false));
  }

  private void saveFile(byte[] data, String name) {
    if (h.act() instanceof MainActivity) ((MainActivity) h.act()).saveArtifactBytes(data, name);
    else ui.toast("Saving files is not available here.");
  }

  private void copyText(String label, String text) {
    ClipboardManager cm = (ClipboardManager) h.act().getSystemService(Context.CLIPBOARD_SERVICE);
    if (cm == null) {
      ui.toast("Clipboard unavailable. Select the text and copy it instead.");
      return;
    }
    cm.setPrimaryClip(ClipData.newPlainText("VictorBots " + label, text));
    ui.toast("Copied " + label + ".");
  }

  private void openBrowser(String url) {
    ui.confirm("Open GitHub?", (url.length() > 160 ? url.substring(0, 160) + "…" : url) + "\n\nIt opens in your browser. VictorBots sends nothing to GitHub.", "Open", () -> {
      try {
        h.act().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
      } catch (ActivityNotFoundException e) {
        ui.toast("No browser found to open GitHub.");
      }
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
      PackInstall.Result result = PackInstall.apply(app.db, r.manifest, p, appVersion(), r.files, avatarFiles);
      review = null;
      StringBuilder msg = new StringBuilder(result.botIds.size() + " bot" + (result.botIds.size() == 1 ? "" : "s") + " added. They inherit your provider and policy, start in Approval mode, and nothing has been sent.");
      if (!result.avatarBotIds.isEmpty()) msg.append("\n\n").append(result.avatarBotIds.size()).append(result.avatarBotIds.size() == 1 ? " avatar image was" : " avatar images were").append(" installed.");
      for (String n : result.notes) msg.append("\n\nNote: ").append(n);
      ui.info("Pack installed", msg.toString());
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
