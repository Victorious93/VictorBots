package com.victorious.bots;

import android.content.ComponentName;
import android.content.Intent;

/** The one transport for COMPANION_EXEC. Only {@link ActionGate} may call {@link #deliver}. */
final class DcaExecSender implements ActionGate.Sender {
  private static final String DCA_PACKAGE = "ai.droidcommand.app", DCA_ACTIVITY = "ai.droidcommand.app.companionassist.CompanionExecActivity";
  private final Host h;

  DcaExecSender(Host h) {
    this.h = h;
  }

  @Override
  public void deliver(String requestJson) {
    h.startForResult(new Intent(DcaExecCodec.ACTION).setComponent(new ComponentName(DCA_PACKAGE, DCA_ACTIVITY)).putExtra(DcaBridge.REQUEST, requestJson), MainActivity.DCA_EXEC);
  }
}
