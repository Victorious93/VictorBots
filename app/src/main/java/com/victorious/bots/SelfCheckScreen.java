package com.victorious.bots;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.view.accessibility.AccessibilityManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/**
 * More → Self-check. Read-only status rows. Collects local facts and shows {@link SelfCheck} rows.
 * It does not send a request, start DroidCommand, call a provider, or change settings.
 * The Keystore check uses one throwaway alias and deletes only that alias.
 */
final class SelfCheckScreen {
  static final String THROWAWAY_ALIAS = "victorbots-selfcheck-throwaway";
  static final String PROVIDER_ALIAS = "victorbots-provider";
  private static final String TEST_TEXT = "victorbots-self-check";

  private final Host h;
  private final Ui ui;
  private final BotApp app;

  SelfCheckScreen(Host h) {
    this.h = h;
    this.ui = h.ui();
    this.app = h.app();
  }

  void render(LinearLayout body) {
    SelfCheck.Facts facts = collect();
    List<SelfCheck.Row> rows = SelfCheck.evaluate(facts);

    body.addView(ui.text("SELF-CHECK", 11, Ui.ACCENT));
    body.addView(ui.heading("What this phone reports right now.", 26));
    LinearLayout intro = ui.card(body);
    intro.addView(ui.text("Read-only. This screen does not send anything, start DroidCommand, call a provider, or change settings. Copy report puts a plain-text summary on the clipboard.", 13, Ui.MUTED));

    TextView summary = ui.text(countLine(rows), 13, Ui.FG);
    ui.live(summary);
    body.addView(summary);

    for (SelfCheck.Row row : rows) {
      LinearLayout c = ui.card(body);
      c.addView(ui.heading(row.label, 16));
      int col = row.status == SelfCheck.Status.OK ? Ui.ACCENT
          : row.status == SelfCheck.Status.FAILED ? Ui.BAD
          : row.status == SelfCheck.Status.WARNING ? Ui.WARN : Ui.MUTED;
      c.addView(ui.text(row.status.label, 13, col));
      c.addView(ui.text(row.detail, 12, Ui.FG));
      ui.combineRow(c, row.label + ". " + row.status.label + ". " + row.detail, null);
    }

    final String report = SelfCheck.report(rows);
    body.addView(ui.button("Copy report", () -> copy(report), true));
    body.addView(ui.text("The copied report has no API keys, account ids, chat content, or bot instructions.", 11, Ui.MUTED));
  }

  private void copy(String report) {
    ClipboardManager cm = (ClipboardManager) h.act().getSystemService(Context.CLIPBOARD_SERVICE);
    if (cm == null) {
      ui.info("Not copied", "The clipboard is not available.");
      return;
    }
    cm.setPrimaryClip(ClipData.newPlainText("VictorBots self-check", report));
    ui.toast("Self-check report copied");
  }

  private static String countLine(List<SelfCheck.Row> rows) {
    int ok = 0, warn = 0, missing = 0, failed = 0;
    for (SelfCheck.Row r : rows) {
      if (r.status == SelfCheck.Status.OK) ok++;
      else if (r.status == SelfCheck.Status.WARNING) warn++;
      else if (r.status == SelfCheck.Status.NOT_SET_UP) missing++;
      else failed++;
    }
    return ok + " OK · " + warn + " Warning · " + missing + " Not set up · " + failed + " Failed";
  }

  SelfCheck.Facts collect() {
    SelfCheck.Facts f = new SelfCheck.Facts();
    Context c = h.act();
    PackageManager pm = c.getPackageManager();

    try {
      PackageInfo own = pm.getPackageInfo(c.getPackageName(), 0);
      f.versionName = own.versionName == null ? "" : own.versionName;
      f.versionCode = own.versionCode;
    } catch (Exception ignored) {
      f.versionName = "";
    }
    try {
      f.ownSignerSha256 = signerOf(pm, c.getPackageName());
      f.ownSignerReadable = !f.ownSignerSha256.isEmpty();
    } catch (Exception ignored) {
      f.ownSignerReadable = false;
    }

    f.sdkInt = Build.VERSION.SDK_INT;
    f.androidRelease = Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE;

    try {
      pm.getPackageInfo(DcaBridge.PACKAGE, 0);
      f.droidCommandInstalled = true;
    } catch (Exception ignored) {
      f.droidCommandInstalled = false;
    }

    String pin = c.getSharedPreferences("settings", 0).getString("pin", DcaBridge.DEBUG_PIN);
    f.trustedPin = pin == null ? DcaBridge.DEBUG_PIN : pin;
    if (f.droidCommandInstalled) {
      try {
        DcaBridge.fingerprint(c);
        f.droidCommandSignerReadable = true;
        try {
          DcaBridge.verify(c, f.trustedPin);
          f.droidCommandSignerMatches = true;
        } catch (Exception mismatch) {
          f.droidCommandSignerMatches = false;
        }
      } catch (Exception unreadable) {
        f.droidCommandSignerReadable = false;
        f.droidCommandSignerMatches = false;
      }
      f.assistResolves = resolves(pm, DcaBridge.ACTION);
      f.execResolves = DcaExecSender.targetResolves(c);
    }

    keystore(f);

    try {
      JSONObject v = app.db.one("PRAGMA user_version");
      if (v != null) {
        if (v.has("user_version")) f.schemaVersion = v.optInt("user_version", -1);
        else {
          java.util.Iterator<String> keys = v.keys();
          if (keys.hasNext()) f.schemaVersion = v.optInt(keys.next(), -1);
        }
      }
    } catch (Exception ignored) {
      f.schemaVersion = -1;
    }
    f.expectedSchema = Migrations.VERSION;

    try {
      for (Profile p : app.profiles.all()) {
        if (p.kind == Policy.Kind.CLOUD && p.base != null && !p.base.trim().isEmpty()) {
          f.httpsConfigured = true;
          f.httpsHost = p.base;
          break;
        }
      }
    } catch (Exception ignored) {
      f.httpsConfigured = false;
    }

    try {
      CloudBudget.Status budget = CloudBudget.status(app.db, app.kv, System.currentTimeMillis());
      f.budgetOn = budget.limits.any();
      f.budgetUsage = budget.tokens.toString() + " tokens";
    } catch (Exception ignored) {
      f.budgetOn = false;
      f.budgetUsage = "";
    }

    bots(f);

    try {
      AccessibilityManager am = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
      f.talkBackOn = am != null && am.isTouchExplorationEnabled();
    } catch (Exception ignored) {
      f.talkBackOn = false;
    }
    f.widthDp = ui.widthDp();
    f.widthClass = LayoutMetrics.widthClass(f.widthDp).name().toLowerCase(java.util.Locale.ROOT);
    return f;
  }

  private void bots(SelfCheck.Facts f) {
    try {
      List<JSONObject> bots = app.db.rows("SELECT id, name FROM bots");
      f.botCount = bots.size();
      java.util.Set<String> names = new java.util.HashSet<>();
      for (JSONObject b : bots) names.add(b.optString("name"));
      int starters = 0;
      for (String s : SelfCheck.STARTERS) if (names.contains(s)) starters++;
      f.starterBotsPresent = starters;
      f.starterBotsExpected = SelfCheck.STARTERS.length;
      List<BotAppAccess.App> apps = BotAppAccess.appsFor(app.kv);
      int access = 0, scoped = 0;
      for (JSONObject b : bots) {
        long id = b.optLong("id");
        boolean anyAccess = false, anyScope = false;
        for (BotAppAccess.App a : apps) {
          if (BotAppAccess.isAppAllowed(app.kv, id, a.id)) anyAccess = true;
          if (BotAppAccess.accountRestricted(app.kv, id, a.id)) anyScope = true;
        }
        if (anyAccess) access++;
        if (anyScope) scoped++;
      }
      f.botsWithAppAccess = access;
      f.botsWithAccountScope = scoped;
    } catch (Exception ignored) {
      // Leave counts at zero; the bots row then warns.
    }
  }

  private static boolean resolves(PackageManager pm, String action) {
    try {
      Intent i = new Intent(action).setPackage(DcaBridge.PACKAGE);
      List<?> found = pm.queryIntentActivities(i, 0);
      return found != null && !found.isEmpty();
    } catch (Exception e) {
      return false;
    }
  }

  private static String signerOf(PackageManager pm, String pkg) throws Exception {
    PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
    if (info.signingInfo == null || info.signingInfo.getApkContentsSigners().length != 1) return "";
    byte[] digest = MessageDigest.getInstance("SHA-256")
        .digest(info.signingInfo.getApkContentsSigners()[0].toByteArray());
    StringBuilder b = new StringBuilder();
    for (byte v : digest) b.append(String.format(java.util.Locale.ROOT, "%02X", v));
    return b.toString();
  }

  private static void keystore(SelfCheck.Facts f) {
    if (THROWAWAY_ALIAS.equals(PROVIDER_ALIAS)) {
      f.keystoreProblem = "The throwaway alias must not be the provider key alias.";
      return;
    }
    KeyStore ks = null;
    try {
      ks = KeyStore.getInstance("AndroidKeyStore");
      ks.load(null);
      if (ks.containsAlias(THROWAWAY_ALIAS)) ks.deleteEntry(THROWAWAY_ALIAS);
      KeyGenerator kg = KeyGenerator.getInstance("AES", "AndroidKeyStore");
      kg.init(new KeyGenParameterSpec.Builder(THROWAWAY_ALIAS,
          KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
          .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
          .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
          .build());
      SecretKey key = kg.generateKey();
      Cipher enc = Cipher.getInstance("AES/GCM/NoPadding");
      enc.init(Cipher.ENCRYPT_MODE, key);
      byte[] iv = enc.getIV();
      byte[] cipherText = enc.doFinal(TEST_TEXT.getBytes(StandardCharsets.UTF_8));
      Cipher dec = Cipher.getInstance("AES/GCM/NoPadding");
      dec.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
      String back = new String(dec.doFinal(cipherText), StandardCharsets.UTF_8);
      f.keystoreRoundTripOk = TEST_TEXT.equals(back);
      if (!f.keystoreRoundTripOk) f.keystoreProblem = "The throwaway Keystore key did not decrypt the test string.";
    } catch (Exception e) {
      f.keystoreRoundTripOk = false;
      f.keystoreProblem = "The throwaway Keystore check failed.";
    } finally {
      try {
        if (ks == null) {
          ks = KeyStore.getInstance("AndroidKeyStore");
          ks.load(null);
        }
        if (ks.containsAlias(THROWAWAY_ALIAS)) ks.deleteEntry(THROWAWAY_ALIAS);
        f.keystoreAliasRemoved = !ks.containsAlias(THROWAWAY_ALIAS);
      } catch (Exception e) {
        f.keystoreAliasRemoved = false;
      }
    }
  }
}
