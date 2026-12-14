package com.victorious.bots;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Victorious Framework: the guided "Connect DroidCommand" screen (More, Connect DroidCommand; also reached from the Bots
 * home card, the DroidCommand link page, the DroidCommand provider card and the chat's provider picker).
 *
 * <p>All decisions are in {@link ConnectWizard} (pure Java, JVM-tested). This class only reads the phone (is the package
 * visible through the manifest's {@code <queries>} entry, what {@link DcaBridge#fingerprint} and {@link DcaBridge#verify}
 * say), opens DroidCommand's own launcher screen for pairing, and sends the one fixed test ask over the existing
 * COMPANION_ASSIST path with {@link DcaBridge#request}. It never pairs, approves, retries or executes anything; pairing
 * and every Allow happen inside DroidCommand. NEVER RUN on a device in the session that wrote it.
 */
final class ConnectScreen {
  private final Host h;
  private final Ui ui;
  private final BotApp app;

  ConnectScreen(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
  }

  private SharedPreferences prefs() {
    return h.act().getSharedPreferences("settings", 0);
  }

  private String pin() {
    return prefs().getString("pin", DcaBridge.DEBUG_PIN);
  }

  /** Reads the phone. Nothing is sent. */
  ConnectWizard.Input probe() {
    SharedPreferences p = prefs();
    ConnectWizard.Input in = new ConnectWizard.Input();
    in.now = System.currentTimeMillis();
    String pin = pin();
    try {
      in.pin = Rules.pin(pin);
    } catch (IllegalArgumentException e) {
      in.pin = pin;
    }
    in.customPin = !DcaBridge.DEBUG_PIN.equals(in.pin);
    in.verifiedBefore = p.getBoolean("dca_verified", false);
    in.last = ConnectWizard.Test.fromJson(p.getString(ConnectWizard.PREF_LAST, ""));
    in.testSince = p.getLong(ConnectWizard.PREF_PENDING, 0);
    in.otherBusy = otherBusy(p, in.now);
    try {
      // Android 11+ hides other packages unless they are declared: the manifest's <queries> names ai.droidcommand.app.
      h.act().getPackageManager().getPackageInfo(DcaBridge.PACKAGE, 0);
      in.installed = true;
    } catch (PackageManager.NameNotFoundException e) {
      in.installed = false;
      return in;
    }
    try {
      in.installedFingerprint = DcaBridge.fingerprint(h.act());
    } catch (SecurityException e) {
      in.signer = ConnectWizard.Signer.UNAVAILABLE;
      return in;
    } catch (PackageManager.NameNotFoundException e) {
      in.installed = false;
      return in;
    } catch (Exception e) {
      in.signer = ConnectWizard.Signer.ERROR;
      return in;
    }
    try {
      DcaBridge.verify(h.act(), pin); // the same pin check every DroidCommand request uses
      in.signer = ConnectWizard.Signer.MATCH;
    } catch (SecurityException | IllegalArgumentException e) {
      in.signer = ConnectWizard.Signer.MISMATCH;
    } catch (Exception e) {
      in.signer = ConnectWizard.Signer.ERROR;
    }
    return in;
  }

  /** A chat reply, job request or model list to DroidCommand is waiting (the same markers MainActivity uses). */
  static boolean otherBusy(SharedPreferences p, long now) {
    return ConnectWizard.busy(p.getLong("dca_reply", 0), p.getLong("dca_exec_job", 0), p.getLong("dca_models_pending", 0), ConnectWizard.PENDING_MS, 0, now);
  }

  void render(LinearLayout body) {
    ConnectWizard.Input in = probe();
    ConnectWizard.View v = ConnectWizard.evaluate(in);
    body.addView(ui.text("CONNECT DROIDCOMMAND", 11, Ui.ACCENT));
    body.addView(ui.heading("Guided setup.", 28));
    TextView summary = ui.text(v.summary, 15, v.connected ? Ui.ACCENT : Ui.FG);
    summary.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
    body.addView(summary);
    body.addView(ui.text("VictorBots asks DroidCommand AI on this phone for text replies. DroidCommand owns pairing and shows its own Allow screen for every request; VictorBots never approves anything for you and runs no tools.", 12, Ui.MUTED));
    for (ConnectWizard.Row r : v.rows) {
      LinearLayout c = ui.card(body);
      c.setContentDescription(r.spoken());
      c.setFocusable(true);
      int colour = r.status == ConnectWizard.Status.OK ? Ui.ACCENT : r.status == ConnectWizard.Status.FAILED ? Ui.WARN : r.status == ConnectWizard.Status.WAITING ? Ui.ACCENT2 : Ui.MUTED;
      c.addView(ui.text("STEP " + (r.step.ordinal() + 1) + " \u00b7 " + r.status.label.toUpperCase(java.util.Locale.ROOT), 10, colour));
      c.addView(ui.heading(r.step.title, 18));
      c.addView(ui.text(r.detail, 13, Ui.FG));
      if (!r.fix.isEmpty()) c.addView(ui.text(r.fix, 12, Ui.MUTED));
      addAction(c, r.action, in, v);
    }
    LinearLayout foot = ui.card(body);
    foot.addView(ui.text("Trusted DroidCommand certificate (SHA-256): " + ConnectWizard.colons(in.pin) + (in.customPin ? " (saved by you)" : " (default development pin)"), 11, Ui.MUTED));
    foot.addView(ui.button("Check again", h::refresh, false));
    foot.addView(ui.button("DroidCommand link details and pin", () -> h.go("More", "dca", 0), false));
    if (!ConnectWizard.showHomeCard(in.verifiedBefore, prefs().getBoolean(ConnectWizard.PREF_CARD_HIDDEN, false)))
      foot.addView(ui.text("The setup card on the Bots screen is hidden. This screen stays under More.", 11, Ui.MUTED));
  }

  private void addAction(LinearLayout c, ConnectWizard.Action a, ConnectWizard.Input in, ConnectWizard.View v) {
    switch (a) {
      case INSTALL:
        c.addView(ui.button(a.label, this::openDownloads, true));
        c.addView(ui.button("Check again", h::refresh, false));
        break;
      case CHECK_AGAIN:
        c.addView(ui.button(a.label, h::refresh, false));
        break;
      case SHOW_FINGERPRINT:
        c.addView(ui.button(a.label, () -> ui.info("Compare fingerprints", "Installed DroidCommand:\n" + (in.installedFingerprint.isEmpty() ? "unknown" : ConnectWizard.colons(in.installedFingerprint)) + "\n\nTrusted by VictorBots:\n" + ConnectWizard.colons(in.pin) + "\n\nThey differ, so VictorBots sends nothing to this DroidCommand. Change the trusted pin only if you know who signed this build."), false));
        c.addView(ui.button("Get DroidCommand AI", this::openDownloads, false));
        break;
      case OPEN_DROIDCOMMAND:
        c.addView(ui.button(a.label, this::openDroidCommand, false));
        break;
      case SEND_TEST: {
        Button b = ui.button(v.canSendTest ? a.label : a.label + " (not available yet)", this::sendTest, true);
        b.setEnabled(v.canSendTest);
        c.addView(b);
        if (!v.canSendTest) c.addView(ui.text(v.sendBlockedReason, 11, Ui.WARN));
        break;
      }
      case STOP_WAITING:
        c.addView(ui.button(a.label, () -> ui.confirm("Stop waiting?", "VictorBots stops waiting for this test reply. Nothing is sent again. If DroidCommand answers later, the answer is still shown.", "Stop waiting", () -> {
          prefs().edit().remove(ConnectWizard.PREF_PENDING).commit();
          h.refresh();
        }), false));
        break;
      default:
        break;
    }
  }

  private void openDownloads() {
    try {
      h.act().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(ConnectWizard.DOWNLOADS)));
    } catch (Exception e) {
      ui.info("Get DroidCommand AI", "No browser could open the link. Visit " + ConnectWizard.DOWNLOADS + " on this phone.");
    }
  }

  /** Opens DroidCommand's own main screen. VictorBots has no pairing screen of its own and sends nothing here. */
  private void openDroidCommand() {
    Intent launch = h.act().getPackageManager().getLaunchIntentForPackage(DcaBridge.PACKAGE);
    if (launch == null) {
      ui.info("DroidCommand AI", "DroidCommand could not be opened from here. Open it from your app drawer, then go to Settings, Password pairing.");
      return;
    }
    ui.confirm("Set up pairing in DroidCommand", "DroidCommand opens next. In DroidCommand:\n\n1. Open Settings, then Password pairing.\n2. Save a pairing password (8 characters or more) and switch on Allow password pairing.\n3. Come back to VictorBots and tap Send test ask.\n4. When DroidCommand shows the request, check that it names VictorBots, type the pairing password and tap Allow.\n\nVictorBots never sees that password.", "Open DroidCommand", () -> {
      try {
        h.act().startActivity(launch);
      } catch (Exception e) {
        ui.info("DroidCommand AI", "DroidCommand could not be opened from here. Open it from your app drawer.");
      }
    });
  }

  /** One fixed message over COMPANION_ASSIST. One DroidCommand request at a time; never resent automatically. */
  private void sendTest() {
    SharedPreferences p = prefs();
    long now = System.currentTimeMillis();
    if (otherBusy(p, now) || ConnectWizard.testPending(p.getLong(ConnectWizard.PREF_PENDING, 0), now)) {
      ui.info("Not sent", "A DroidCommand request is already waiting. Finish it first.");
      return;
    }
    ui.confirm("Send a test ask to DroidCommand?", "VictorBots sends one fixed message:\n\n\u201c" + ConnectWizard.TEST_USER + "\u201d\n\nNo chat, bot instructions, memory or attachment is included. DroidCommand asks you to Allow it (and, the first time, for its pairing password). DroidCommand decides which model answers and where the text goes.", "Send test", () -> {
      try {
        DcaBridge.verify(h.act(), pin());
        Intent request = DcaBridge.request(ConnectWizard.testTurns(), null);
        if (otherBusy(prefs(), System.currentTimeMillis())) throw new IllegalStateException("A DroidCommand request is already waiting. Finish it first.");
        prefs().edit().putLong(ConnectWizard.PREF_PENDING, System.currentTimeMillis()).commit();
        try {
          h.startForResult(request, MainActivity.DCA_TEST);
        } catch (Exception e) {
          prefs().edit().remove(ConnectWizard.PREF_PENDING).putString(ConnectWizard.PREF_LAST, ConnectWizard.notSent("DroidCommand's text interface could not be opened. Install a DroidCommand build that includes the VictorBots entry.", System.currentTimeMillis()).toJson()).commit();
          h.refresh();
        }
      } catch (Exception e) {
        prefs().edit().putString(ConnectWizard.PREF_LAST, ConnectWizard.notSent(e.getMessage(), System.currentTimeMillis()).toJson()).commit();
        h.refresh();
      }
    });
  }

  /** Called by MainActivity for {@link MainActivity#DCA_TEST}. Records what DroidCommand said; never resends. */
  void onTestResult(int result, Intent data) {
    SharedPreferences p = prefs();
    long now = System.currentTimeMillis();
    ConnectWizard.Test t;
    if (result == android.app.Activity.RESULT_OK) {
      try {
        DcaBridge.verify(h.act(), pin());
        t = ConnectWizard.result(true, DcaBridge.reply(data), now);
      } catch (Exception e) {
        t = new ConnectWizard.Test(ConnectWizard.Outcome.FAILED, now, "", "The reply was not accepted: " + e.getMessage());
      }
    } else {
      t = ConnectWizard.result(false, null, now);
    }
    SharedPreferences.Editor e = p.edit().remove(ConnectWizard.PREF_PENDING).putString(ConnectWizard.PREF_LAST, t.toJson());
    if (t.outcome == ConnectWizard.Outcome.REPLIED) e.putBoolean("dca_verified", true);
    e.commit();
    app.gateway.logDroidCommand(0, Policy.Purpose.DIAGNOSTIC, t.outcome == ConnectWizard.Outcome.REPLIED, t.outcome == ConnectWizard.Outcome.REPLIED ? "" : t.outcome == ConnectWizard.Outcome.REFUSED ? "cancelled" : "test failed");
  }

  /** The Bots home card: shown until a DroidCommand reply arrives or the owner hides it. */
  void homeCard(LinearLayout body) {
    SharedPreferences p = prefs();
    if (!ConnectWizard.showHomeCard(p.getBoolean("dca_verified", false), p.getBoolean(ConnectWizard.PREF_CARD_HIDDEN, false))) return;
    LinearLayout c = ui.card(body);
    c.addView(ui.text("FIRST RUN \u00b7 OPTIONAL", 10, Ui.ACCENT2));
    c.addView(ui.heading("Connect DroidCommand AI", 18));
    c.addView(ui.text("Chat through DroidCommand on this phone: four checks with a fix for each. You can also use a cloud or PC provider instead.", 12, Ui.MUTED));
    c.addView(ui.button("Start guided setup", () -> h.go("More", "connect", 0), true));
    c.addView(ui.button("Not now (it stays under More)", () -> {
      prefs().edit().putBoolean(ConnectWizard.PREF_CARD_HIDDEN, true).apply();
      h.refresh();
    }, false));
  }
}
