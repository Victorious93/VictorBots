package com.victorious.bots;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/** The one transport for COMPANION_EXEC. Only {@link ActionGate} may call {@link #deliver}. */
final class DcaExecSender implements ActionGate.Sender {
  private static final String DCA_PACKAGE = "ai.droidcommand.app", DCA_ACTIVITY = "ai.droidcommand.app.companionexec.CompanionExecActivity";
  private final Host h;

  DcaExecSender(Host h) {
    this.h = h;
  }

  @Override
  public void deliver(String requestJson) {
    h.startForResult(new Intent(DcaExecCodec.ACTION).setComponent(new ComponentName(DCA_PACKAGE, DCA_ACTIVITY)).putExtra(DcaBridge.REQUEST, requestJson), MainActivity.DCA_EXEC);
  }

  /** Read-only: true when the COMPANION_EXEC activity is installed. Does not start it or send a request. */
  static boolean targetResolves(Context c) {
    try {
      c.getPackageManager().getActivityInfo(new ComponentName(DCA_PACKAGE, DCA_ACTIVITY), 0);
      return true;
    } catch (PackageManager.NameNotFoundException missing) {
      return false;
    } catch (Exception e) {
      return false;
    }
  }
}
