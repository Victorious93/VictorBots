package com.victorious.bots;

import java.net.URI;
import java.util.*;

/**
 * Pure-Java evaluation and report formatting for the read-only Self-check screen.
 * Callers collect facts; this class never talks to Android, a provider, or DroidCommand,
 * and it never changes settings. The copied report is built only from the rows below,
 * then passed through {@link Redact}, so keys, account ids, chat text and bot instructions
 * are not part of the report unless a caller put them into a fact. Hosts are reduced to a hostname.
 */
public final class SelfCheck {
  public enum Status {
    OK("OK"),
    WARNING("Warning"),
    NOT_SET_UP("Not set up"),
    FAILED("Failed");

    public final String label;

    Status(String label) {
      this.label = label;
    }
  }

  public static final class Row {
    public final String label;
    public final Status status;
    public final String detail;

    public Row(String label, Status status, String detail) {
      this.label = label == null ? "" : label;
      this.status = status == null ? Status.FAILED : status;
      this.detail = detail == null ? "" : detail;
    }
  }

  /** Facts gathered by the Android screen. Strings that must not be copied stay out of this struct. */
  public static final class Facts {
    public String versionName = "";
    public int versionCode;
    public String ownSignerSha256 = "";
    public boolean ownSignerReadable;
    public int sdkInt;
    public String androidRelease = "";

    public boolean droidCommandInstalled;
    public boolean droidCommandSignerReadable;
    public boolean droidCommandSignerMatches;
    public String trustedPin = "";
    public boolean assistResolves;
    public boolean execResolves;

    public boolean keystoreRoundTripOk;
    public boolean keystoreAliasRemoved;
    public String keystoreProblem = "";

    public int schemaVersion = -1;
    public int expectedSchema = Migrations.VERSION;

    public boolean httpsConfigured;
    public String httpsHost = "";
    public boolean budgetOn;
    public String budgetUsage = "";

    public int botCount;
    public int starterBotsPresent;
    public int starterBotsExpected = 4;
    public int botsWithAppAccess;
    public int botsWithAccountScope;

    public boolean talkBackOn;
    public String widthClass = "";
    public int widthDp;
  }

  public static final String[] STARTERS = {
    "Chief of Staff", "Android Engineer", "QA Auditor", "Knowledge Keeper"
  };

  private SelfCheck() {}

  public static List<Row> evaluate(Facts f) {
    if (f == null) f = new Facts();
    List<Row> rows = new ArrayList<>();
    rows.add(appRow(f));
    rows.add(androidRow(f));
    rows.add(droidInstalledRow(f));
    rows.add(droidSignerRow(f));
    rows.add(targetRow("COMPANION_ASSIST target", f, f.assistResolves));
    rows.add(targetRow("COMPANION_EXEC target", f, f.execResolves));
    rows.add(keystoreRow(f));
    rows.add(schemaRow(f));
    rows.add(httpsRow(f));
    rows.add(budgetRow(f));
    rows.add(botsRow(f));
    rows.add(accessRow(f));
    rows.add(accountsRow(f));
    rows.add(talkBackRow(f));
    rows.add(widthRow(f));
    rows.add(outsideRow());
    return rows;
  }

  static Row appRow(Facts f) {
    String name = safe(f.versionName);
    String signer = f.ownSignerReadable ? colons(f.ownSignerSha256) : "";
    if (name.isEmpty() || !f.ownSignerReadable || signer.isEmpty()) {
      return new Row("App version and signer", Status.FAILED,
          "VictorBots could not read its own version or signing certificate.");
    }
    return new Row("App version and signer", Status.OK,
        "Version " + name + " (code " + f.versionCode + "). Signing certificate SHA-256 " + signer + ".");
  }

  static Row androidRow(Facts f) {
    String release = safe(f.androidRelease);
    String shown = "Android " + (release.isEmpty() ? "unknown" : release) + " (API " + f.sdkInt + ").";
    if (f.sdkInt < 28) {
      return new Row("Android version", Status.FAILED, shown + " VictorBots needs Android 9 (API 28) or newer.");
    }
    return new Row("Android version", Status.OK, shown + " This meets the Android 9 (API 28) minimum.");
  }

  static Row droidInstalledRow(Facts f) {
    if (!f.droidCommandInstalled) {
      return new Row("DroidCommand AI installed", Status.NOT_SET_UP,
          "DroidCommand AI (ai.droidcommand.app) is not installed on this phone. VictorBots still works without it.");
    }
    return new Row("DroidCommand AI installed", Status.OK, "DroidCommand AI (ai.droidcommand.app) is installed.");
  }

  static Row droidSignerRow(Facts f) {
    if (!f.droidCommandInstalled) {
      return new Row("DroidCommand signer", Status.NOT_SET_UP,
          "Not checked, because DroidCommand AI is not installed.");
    }
    if (!f.droidCommandSignerReadable) {
      return new Row("DroidCommand signer", Status.FAILED,
          "The DroidCommand signing certificate could not be read. VictorBots sends nothing to it.");
    }
    if (!f.droidCommandSignerMatches) {
      return new Row("DroidCommand signer", Status.FAILED,
          "The installed DroidCommand certificate does not match the trusted pin " + colons(f.trustedPin) + ". VictorBots sends nothing to it.");
    }
    return new Row("DroidCommand signer", Status.OK,
        "The installed DroidCommand certificate matches the trusted pin " + colons(f.trustedPin) + ".");
  }

  static Row targetRow(String label, Facts f, boolean resolves) {
    if (!f.droidCommandInstalled) {
      return new Row(label, Status.NOT_SET_UP, "Not checked, because DroidCommand AI is not installed.");
    }
    if (!resolves) {
      return new Row(label, Status.WARNING,
          "DroidCommand AI is installed, but this phone did not resolve the " + label.replace(" target", "") + " activity. Nothing was started.");
    }
    return new Row(label, Status.OK, "The " + label.replace(" target", "") + " activity resolves. Nothing was started.");
  }

  static Row keystoreRow(Facts f) {
    if (f.keystoreRoundTripOk && f.keystoreAliasRemoved) {
      return new Row("Android Keystore", Status.OK,
          "A throwaway Keystore key encrypted and decrypted a fixed test string, and that throwaway alias was deleted. Saved provider keys were not touched.");
    }
    String why = safe(f.keystoreProblem);
    if (why.isEmpty()) why = "The throwaway Keystore check did not finish cleanly.";
    if (!f.keystoreAliasRemoved) why = why + " The throwaway alias may still be present.";
    return new Row("Android Keystore", Status.FAILED, why);
  }

  static Row schemaRow(Facts f) {
    if (f.schemaVersion == f.expectedSchema) {
      return new Row("Database schema", Status.OK,
          "Schema version " + f.schemaVersion + " matches the expected version " + f.expectedSchema + ".");
    }
    return new Row("Database schema", Status.FAILED,
        "Schema version " + f.schemaVersion + " does not match the expected version " + f.expectedSchema + ".");
  }

  static Row httpsRow(Facts f) {
    if (!f.httpsConfigured) {
      return new Row("HTTPS provider", Status.NOT_SET_UP,
          "No HTTPS cloud provider is configured. This is optional.");
    }
    String host = hostOnly(f.httpsHost);
    if (host.isEmpty()) {
      return new Row("HTTPS provider", Status.WARNING,
          "An HTTPS cloud provider is configured, but its host could not be read. The key is not shown.");
    }
    return new Row("HTTPS provider", Status.OK,
        "An HTTPS cloud provider is configured. Host: " + host + ". The key is not shown.");
  }

  static Row budgetRow(Facts f) {
    String usage = usageOnly(f.budgetUsage);
    if (!f.budgetOn) {
      return new Row("Daily cloud budget", Status.OK,
          "The daily cloud budget is off." + (usage.isEmpty() ? "" : " Today's stored cloud usage: " + usage + "."));
    }
    return new Row("Daily cloud budget", Status.OK,
        "The daily cloud budget is on." + (usage.isEmpty() ? "" : " Today's stored cloud usage: " + usage + "."));
  }

  static Row botsRow(Facts f) {
    String detail = f.botCount + (f.botCount == 1 ? " bot. " : " bots. ")
        + f.starterBotsPresent + " of " + f.starterBotsExpected + " starter bots are present.";
    if (f.botCount <= 0) {
      return new Row("Bots", Status.WARNING, "No bots are saved. " + detail);
    }
    if (f.starterBotsPresent < f.starterBotsExpected) {
      return new Row("Bots", Status.WARNING, detail);
    }
    return new Row("Bots", Status.OK, detail);
  }

  static Row accessRow(Facts f) {
    return new Row("App access", Status.OK,
        f.botsWithAppAccess + (f.botsWithAppAccess == 1 ? " bot has" : " bots have")
            + " any app access turned on. Counts only.");
  }

  static Row accountsRow(Facts f) {
    return new Row("Account scoping", Status.OK,
        f.botsWithAccountScope + (f.botsWithAccountScope == 1 ? " bot has" : " bots have")
            + " an allowed-account list. Account ids are not shown.");
  }

  static Row talkBackRow(Facts f) {
    return new Row("TalkBack", Status.OK,
        f.talkBackOn ? "TalkBack touch exploration is on." : "TalkBack touch exploration is off.");
  }

  static Row widthRow(Facts f) {
    String wc = safe(f.widthClass);
    if (wc.isEmpty()) wc = "unknown";
    return new Row("Screen width", Status.OK,
        "Width class " + wc + " at " + f.widthDp + " dp.");
  }

  static Row outsideRow() {
    return new Row("Outside-content guard", Status.OK,
        "The outside-content send guard is always on. There is no switch to turn it off.");
  }

  /** Plain-text report. Only row labels, statuses and details are included, then redacted. */
  public static String report(List<Row> rows) {
    StringBuilder b = new StringBuilder();
    b.append("VictorBots self-check\n");
    b.append("Read-only. Nothing was sent.\n");
    if (rows != null) {
      for (Row r : rows) {
        if (r == null) continue;
        b.append(r.label).append(": ").append(r.status.label).append(". ").append(r.detail).append('\n');
      }
    }
    String out = Redact.text(b.toString());
    out = out.replaceAll("(?i)\\b(account[_ -]?id|profile[_ -]?id|sim[_ -]?slot)\\s*[=:]\\s*\\S+", "$1 [redacted]");
    out = out.replaceAll("(?i)\\b(instructions?)\\s*[=:]\\s*[^\\n]+", "$1 [redacted]");
    return out;
  }

  public static String hostOnly(String raw) {
    if (raw == null) return "";
    String s = raw.trim();
    if (s.isEmpty()) return "";
    try {
      URI u = s.contains("://") ? new URI(s) : new URI("https://" + s);
      String host = u.getHost();
      if (host == null || host.isEmpty()) return "";
      if (host.indexOf('@') >= 0) return "";
      return host.toLowerCase(Locale.ROOT);
    } catch (Exception e) {
      return "";
    }
  }

  public static String colons(String hex) {
    return ConnectWizard.colons(hex == null ? "" : hex);
  }

  /** Keeps a stored usage figure only when it is a count, so an account id cannot ride along. */
  static String usageOnly(String raw) {
    String s = safe(raw);
    if (s.matches("[0-9]+( tokens)?")) return s.endsWith("tokens") ? s : s + " tokens";
    return "";
  }

  static String safe(String s) {
    if (s == null) return "";
    String t = s.replace('\n', ' ').replace('\r', ' ').trim();
    return t.length() > 180 ? t.substring(0, 180) : t;
  }
}
