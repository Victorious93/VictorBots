package com.victorious.bots;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * Quick Settings tile that opens quick-ask. It only starts {@link MainActivity} with {@link QuickAsk#ACTION} and
 * collapses the shade; it never carries text, never sends anything and never talks to the network or the database.
 * Sending stays the chat screen's Send button. On API 34+ the activity is started through an immutable PendingIntent
 * ({@link #startActivityAndCollapse(PendingIntent)}); older versions use the Intent overload.
 */
public final class QuickAskTile extends TileService {
  @Override
  public void onStartListening() {
    Tile tile = getQsTile();
    if (tile == null) return;
    tile.setLabel(getString(R.string.tile_ask_label));
    tile.setContentDescription(getString(R.string.tile_ask_description));
    tile.setState(Tile.STATE_INACTIVE);
    tile.updateTile();
  }

  @Override
  public void onClick() {
    if (isLocked()) unlockAndRun(this::open);
    else open();
  }

  /** Same QUICK_ASK intent as the widget's Ask… button and the launcher shortcut. */
  private void open() {
    Intent i = new Intent(QuickAsk.ACTION).setClass(this, MainActivity.class).putExtra(QuickAsk.EXTRA_CHOOSE, false);
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    if (Build.VERSION.SDK_INT >= 34) {
      startActivityAndCollapse(
          PendingIntent.getActivity(this, 10, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    } else {
      startActivityAndCollapse(i);
    }
  }
}
