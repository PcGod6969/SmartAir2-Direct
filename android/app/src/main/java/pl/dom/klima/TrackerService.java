package pl.dom.klima;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Reads the AC mode once a minute and stores it in the local usage log (UsageDb). */
public class TrackerService extends Service {

    private static final long PERIOD_MS = 60_000L;
    private static final String CHANNEL = "tracker";

    private HandlerThread thread;
    private Handler handler;

    public static void start(Context c) {
        Intent i = new Intent(c, TrackerService.class);
        c.startForegroundService(i);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try {
                JSONObject j = Climate.from(TrackerService.this).state();
                // "no_ac": the module is up but the AC is not answering it, so nothing is recorded
                if (!j.optBoolean("no_ac")) {
                    UsageDb.get(TrackerService.this).record(j.getString("mode"), System.currentTimeMillis());
                }
            } catch (Exception ignored) {
                // away from home / module unreachable: no reading
            }
            handler.postDelayed(this, PERIOD_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.tracker_channel), NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_recent_history)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.tracker_text))
                .setContentIntent(open)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }
        thread = new HandlerThread("tracker");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(tick);
    }

    @Override public int onStartCommand(Intent i, int f, int id) { return START_STICKY; }

    @Override
    public void onDestroy() {
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
