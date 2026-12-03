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
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** Keeps the app alive while a timer runs and shows the live "time left" notification. */
public class TimerService extends Service {
    static final String CH_RUN = "live";
    static final String CH_DONE = "done";
    static final int ID_RUN = 7;
    static final int ID_DONE = 8;
    static final String ACTION_CMD = "hr.whitebelt.wbtimer.CMD";
    static volatile boolean alive = false;
    static volatile TimerService inst = null;
    static volatile Bundle cur = new Bundle();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::refresh;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getExtras() != null) cur = intent.getExtras();
        Notification n = build(this, cur);
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(ID_RUN, n);
        }
        inst = this;
        alive = true;
        schedule();
        return START_NOT_STICKY;
    }

    /** New state from the page (start, pause, next round...). */
    static void update(Bundle b) {
        cur = b;
        TimerService s = inst;
        if (s != null) s.handler.post(s::refresh);
    }

    /** Redraw the notification so the time in its title is always current. */
    private void refresh() {
        handler.removeCallbacks(tick);
        try {
            getSystemService(NotificationManager.class).notify(ID_RUN, build(this, cur));
        } catch (Exception ignored) {}
        schedule();
    }

    private void schedule() {
        handler.removeCallbacks(tick);
        if (!cur.getBoolean("running", false)) return;
        long now = System.currentTimeMillis();
        long when = cur.getLong("when", now);
        // fire just after the displayed second changes
        long ms = cur.getBoolean("down", true) ? Math.floorMod(when - now, 1000L) : 1000L - Math.floorMod(now - when, 1000L);
        handler.postDelayed(tick, ms + 30);
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(tick);
        alive = false;
        inst = null;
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
        try { nm.deleteNotificationChannel("running"); } catch (Exception ignored) {}
        if (nm.getNotificationChannel(CH_RUN) == null) {
            NotificationChannel ch = new NotificationChannel(CH_RUN, "Running timer", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Shows the time left while a timer runs, also on the lock screen");
            ch.setShowBadge(false);
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(CH_DONE) == null) {
            NotificationChannel ch = new NotificationChannel(CH_DONE, "Timer finished", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setSound(null, null);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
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

    static String fmt(long secs) {
        if (secs < 0) secs = 0;
        long h = secs / 3600, m = secs % 3600 / 60, x = secs % 60;
        return h > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, x)
                     : String.format(java.util.Locale.ROOT, "%d:%02d", m, x);
    }

    /** The time to show right now: live while running, frozen while paused. */
    static String timeNow(Bundle b) {
        boolean down = b.getBoolean("down", true);
        if (!b.getBoolean("running", false)) {
            double s = b.getDouble("secs", 0);
            return fmt(down ? (long) Math.ceil(s - 1e-6) : (long) Math.floor(s));
        }
        long now = System.currentTimeMillis(), when = b.getLong("when", now);
        return fmt(down ? (long) Math.ceil((when - now) / 1000.0 - 1e-6) : (now - when) / 1000);
    }

    @SuppressWarnings("deprecation")
    static Notification build(Context c, Bundle b) {
        String time = timeNow(b);
        String title = time + " · " + b.getString("title", "WB Timer");
        String text = b.getString("text", "");
        boolean running = b.getBoolean("running", false);
        Notification.Builder nb = builder(c, CH_RUN)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setTicker(title)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setColor(color(b.getString("color", "#17a34a")))
                .setColorized(true)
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
        ex.putString("android.shortCriticalText", time);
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
