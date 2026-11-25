package com.victorious.bots;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/**
 * Home-screen widget: the pinned bot's name, a name tap that opens the bot chooser and an "Ask…" button. Both only open
 * VictorBots (see {@link QuickAsk}); the widget makes no network request, reads no chat text and sends nothing. It reads
 * only the pinned bot's name from local preferences, so it does not need the database.
 */
public final class AskWidget extends AppWidgetProvider {
  @Override
  public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
    for (int id : ids) manager.updateAppWidget(id, views(context));
  }

  /** Redraws every placed widget, for example after the pinned bot changes. Safe to call when none is placed. */
  public static void refresh(Context context) {
    Context app = context.getApplicationContext();
    AppWidgetManager m = AppWidgetManager.getInstance(app);
    int[] ids = m.getAppWidgetIds(new ComponentName(app, AskWidget.class));
    if (ids != null && ids.length > 0) for (int id : ids) m.updateAppWidget(id, views(app));
  }

  static RemoteViews views(Context context) {
    String name = context.getSharedPreferences("settings", 0).getString(QuickAsk.PREF_NAME, "");
    RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_ask);
    v.setTextViewText(R.id.widget_bot, QuickAsk.widgetLabel(name));
    v.setOnClickPendingIntent(R.id.widget_ask, open(context, false, 1));
    v.setOnClickPendingIntent(R.id.widget_bot, open(context, true, 2));
    return v;
  }

  private static PendingIntent open(Context context, boolean choose, int code) {
    Intent i = new Intent(QuickAsk.ACTION).setClass(context, MainActivity.class).putExtra(QuickAsk.EXTRA_CHOOSE, choose);
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    return PendingIntent.getActivity(context, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
  }
}
