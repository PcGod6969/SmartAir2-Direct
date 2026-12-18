package pl.dom.klima;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * Off timer. The deadline is stored in preferences ("off_at"); an exact system alarm
 * (fires in Doze too) triggers {@link Receiver}, which sends POWER OFF.
 */
public final class OffTimer {

    private static final String KEY = "off_at";
    public static final String ACTION_DONE = "pl.dom.klima.TIMER_DONE";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("klima", Context.MODE_PRIVATE);
    }

    private static PendingIntent intent(Context c) {
        return PendingIntent.getBroadcast(c, 7, new Intent(c, Receiver.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Turns the AC off in delayMs milliseconds. */
    public static void start(Context c, long delayMs) {
        long at = System.currentTimeMillis() + delayMs;
        prefs(c).edit().putLong(KEY, at).apply();
        arm(c, at);
    }

    public static void cancel(Context c) {
        prefs(c).edit().remove(KEY).apply();
        c.getSystemService(AlarmManager.class).cancel(intent(c));
    }

    /** Deadline in epoch ms, or 0 when no timer is set. */
    public static long at(Context c) {
        return prefs(c).getLong(KEY, 0);
    }

    /** After a reboot: re-arms the alarm, or fires right away if the deadline has passed. */
    public static void restore(Context c) {
        long at = at(c);
        if (at > 0) arm(c, Math.max(at, System.currentTimeMillis() + 1000));
    }

    private static void arm(Context c, long at) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(c));
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(c));
        }
    }

    public static class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            PendingResult pr = goAsync();
            new Thread(() -> {
                String msg = c.getString(R.string.timer_done);
                boolean ok = false;
                for (int attempt = 0; attempt < 3 && !ok; attempt++) {
                    try {
                        Climate.from(c).set("mode", "OFF");
                        ok = true;
                    } catch (Exception e) {
                        msg = c.getString(R.string.timer_failed, e.getMessage());
                        try { Thread.sleep(3000); } catch (InterruptedException ignored) { }
                    }
                }
                if (ok) msg = c.getString(R.string.timer_done);
                prefs(c).edit().remove(KEY).apply();
                notify(c, msg);
                c.sendBroadcast(new Intent(ACTION_DONE).setPackage(c.getPackageName()));
                pr.finish();
            }).start();
        }

        private static void notify(Context c, String text) {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("timer", c.getString(R.string.timer_channel), NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            nm.notify(2, new Notification.Builder(c, "timer")
                    .setSmallIcon(android.R.drawable.ic_lock_power_off)
                    .setContentTitle(c.getString(R.string.app_name))
                    .setContentText(text)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build());
        }
    }

    private OffTimer() { }
}
