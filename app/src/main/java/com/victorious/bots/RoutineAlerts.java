package com.victorious.bots;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * Posts routine completion notices. The wording and opt-in rules are in {@link RoutineNotice};
 * this class only talks to the notification manager and requests {@code POST_NOTIFICATIONS} on
 * Android 13 or later, and only when the owner has opted in.
 */
public final class RoutineAlerts {
  public static final int REQUEST = 48;

  public static boolean permissionGranted(Context c) {
    if (Build.VERSION.SDK_INT < 33) return true;
    return c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
  }

  public static boolean shouldRequestPermission(Context c) {
    return Build.VERSION.SDK_INT >= 33 && !permissionGranted(c);
  }

  public static void requestPermission(Activity a) {
    if (a != null && shouldRequestPermission(a)) {
      a.requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, REQUEST);
    }
  }

  public static void ensureChannel(Context c) {
    NotificationManager nm = manager(c);
    if (nm == null) return;
    NotificationChannel ch = new NotificationChannel(RoutineNotice.CHANNEL_ID, "Routine results", NotificationManager.IMPORTANCE_DEFAULT);
    ch.setDescription("When a scheduled routine finishes, and whether it ran on this phone or your PC. The model's reply is not included.");
    nm.createNotificationChannel(ch);
  }

  public static void post(Context c, Routines.Finished f, KV kv) {
    if (c == null || f == null || !RoutineNotice.wanted(kv) || !RoutineNotice.shouldNotify(true, f.status)) return;
    if (!permissionGranted(c)) return;
    ensureChannel(c);
    NotificationManager nm = manager(c);
    if (nm == null) return;
    Intent i = new Intent(c, MainActivity.class);
    i.setAction(RoutineNotice.ACTION);
    i.putExtra(RoutineNotice.EXTRA_UID, f.uid);
    i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
    int id = notifyId(f.uid);
    PendingIntent pi = PendingIntent.getActivity(c, id, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    String title = RoutineNotice.title(f.name, f.status);
    String body = RoutineNotice.body(f.target, f.status, f.error);
    Notification n = new Notification.Builder(c, RoutineNotice.CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_routine_notice)
        .setContentTitle(title)
        .setContentText(body)
        .setStyle(new Notification.BigTextStyle().bigText(body))
        .setContentIntent(pi)
        .setAutoCancel(true)
        .setColor(c.getResources().getColor(R.color.vb_accent, c.getTheme()))
        .build();
    nm.notify("routine", id, n);
  }

  static int notifyId(String uid) {
    int h = uid == null ? 0 : uid.hashCode();
    return h == Integer.MIN_VALUE ? 1 : Math.abs(h);
  }

  private static NotificationManager manager(Context c) {
    return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
  }

  private RoutineAlerts() {}
}
