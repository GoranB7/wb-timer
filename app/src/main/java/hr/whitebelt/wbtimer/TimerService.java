package hr.whitebelt.wbtimer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;

/** Keeps the app alive while a timer runs and shows the live "time left" notification. */
public class TimerService extends Service {
    static final String CH_RUN = "running";
    static final String CH_DONE = "done";
    static final int ID_RUN = 7;
    static final int ID_DONE = 8;
    static final String ACTION_CMD = "hr.whitebelt.wbtimer.CMD";
    static volatile boolean alive = false;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Bundle b = intent != null && intent.getExtras() != null ? intent.getExtras() : new Bundle();
        Notification n = build(this, b);
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(ID_RUN, n);
        }
        alive = true;
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        alive = false;
        super.onDestroy();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        stopSelf();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    static void channels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CH_RUN) == null) {
            NotificationChannel ch = new NotificationChannel(CH_RUN, "Running timer", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Shows the time left while a timer runs");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(CH_DONE) == null) {
            NotificationChannel ch = new NotificationChannel(CH_DONE, "Timer finished", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
    }

    @SuppressWarnings("deprecation")
    private static Notification.Builder builder(Context c, String channel) {
        channels(c);
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, channel) : new Notification.Builder(c);
    }

    private static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent cmd(Context c, String what, int code) {
        Intent i = new Intent(ACTION_CMD).setPackage(c.getPackageName()).putExtra("cmd", what);
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static int color(String hex) {
        try { return Color.parseColor(hex); } catch (Exception e) { return 0xFF17A34A; }
    }

    @SuppressWarnings("deprecation")
    static Notification build(Context c, Bundle b) {
        String title = b.getString("title", "WB Timer");
        String text = b.getString("text", "");
        boolean running = b.getBoolean("running", false);
        Notification.Builder nb = builder(c, CH_RUN)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setColor(color(b.getString("color", "#17a34a")))
                .setCategory(Notification.CATEGORY_STOPWATCH)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(openApp(c));
        if (running) {
            nb.setShowWhen(true).setUsesChronometer(true).setWhen(b.getLong("when", System.currentTimeMillis()));
            if (Build.VERSION.SDK_INT >= 24) nb.setChronometerCountDown(b.getBoolean("down", true));
        } else {
            nb.setShowWhen(false).setUsesChronometer(false);
        }
        nb.addAction(0, running ? "Pause" : "Resume", cmd(c, "toggle", 1));
        String skip = b.getString("skip");
        if (skip != null && !skip.isEmpty()) nb.addAction(0, skip, cmd(c, "skip", 2));
        nb.addAction(0, "Reset", cmd(c, "reset", 3));
        // Android 16+: ask for a "live update" chip with the time in the status bar.
        Bundle ex = new Bundle();
        ex.putBoolean("android.requestPromotedOngoing", true);
        nb.addExtras(ex);
        if (Build.VERSION.SDK_INT >= 31) nb.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return nb.build();
    }

    static void finished(Context c, String title, String text) {
        Notification n = builder(c, CH_DONE)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setColor(0xFF17A34A)
                .setAutoCancel(true)
                .setContentIntent(openApp(c))
                .build();
        c.getSystemService(NotificationManager.class).notify(ID_DONE, n);
    }
}
