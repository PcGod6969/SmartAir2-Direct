package pl.dom.klima;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.time.format.TextStyle;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Single-screen remote for a Haier SmartAir2 air conditioner. */
public class MainActivity extends Activity {

    private static final int BG = Color.rgb(18, 20, 23);
    private static final int CARD = Color.rgb(30, 33, 38);
    private static final int BTN = Color.rgb(44, 48, 55);
    private static final int ACCENT = Color.rgb(64, 156, 255);
    private static final int FAN = Color.rgb(52, 199, 140);
    private static final int OFF_RED = Color.rgb(230, 80, 80);
    private static final int TEXT = Color.rgb(236, 238, 241);
    private static final int MUTED = Color.rgb(140, 146, 156);

    private static final String[] MODE_KEYS = {"HEAT_COOL", "COOL", "HEAT", "DRY", "FAN_ONLY"};
    private static final int[] MODE_NAMES = {R.string.mode_auto, R.string.mode_cool, R.string.mode_heat,
            R.string.mode_dry, R.string.mode_fan};
    private static final String[] FAN_KEYS = {"AUTO", "LOW", "MEDIUM", "HIGH"};
    private static final int[] FAN_NAMES = {R.string.fan_auto, R.string.fan_low, R.string.fan_medium, R.string.fan_high};
    private static final String[] SWING_KEYS = {"OFF", "VERTICAL", "DOWN"};
    private static final int[] SWING_NAMES = {R.string.swing_off, R.string.swing_vertical, R.string.swing_down};

    // Modes in the usage history: fixed order and colours (palette checked for colour-vision deficiency on the card surface)
    private static final String[] H_KEYS = {"cool", "heat", "fan_only", "dry", "heat_cool"};
    private static final int[] H_NAMES = {R.string.mode_cool, R.string.mode_heat, R.string.mode_fan,
            R.string.mode_dry, R.string.mode_auto};
    private static final int[] H_COLORS = {
            Color.parseColor("#338ced"), Color.parseColor("#e76624"), Color.parseColor("#00a888"),
            Color.parseColor("#d28e05"), Color.parseColor("#e24d8b")};

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService hio = Executors.newSingleThreadExecutor();
    private UsageChart chart;
    private TextView histTotal, histDetail;
    private LinearLayout legend;
    private final Button[] rangeButtons = new Button[3];
    private int range = 0; // 0 = 24 h, 1 = month, 2 = year
    private double[][] histValues = new double[0][0];
    private String[] histFullLabels = new String[0];
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;

    private TextView status, currentTemp, targetTemp;
    private Button power, fanOnly;
    private final Map<String, Button> modeButtons = new LinkedHashMap<>();
    private final Map<String, Button> fanButtons = new LinkedHashMap<>();
    private final Map<String, Button> swingButtons = new LinkedHashMap<>();

    private String mode = "OFF", fanMode = "", swingMode = "";
    private double target = Double.NaN;
    private String lastOnMode = "FAN_ONLY";
    private boolean polling = false;
    private boolean searching = false;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!polling) return;
            refresh();
            ui.postDelayed(this, 3000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = Climate.prefs(this);
        lastOnMode = prefs.getString("lastOnMode", "FAN_ONLY");
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        setContentView(buildUi());
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        TrackerService.start(this);
        if (Climate.needsSetup(this) && Climate.HAIER.equals(prefs.getString("backend", Climate.HAIER))) autoDiscover();
    }

    @Override protected void onResume() {
        super.onResume();
        polling = true;
        ui.post(poll);
        ui.post(timerTick);
        registerReceiver(timerDone, new android.content.IntentFilter(OffTimer.ACTION_DONE), RECEIVER_NOT_EXPORTED);
        loadHistory();
    }

    @Override protected void onPause() {
        super.onPause();
        polling = false;
        ui.removeCallbacks(poll);
        ui.removeCallbacks(timerTick);
        unregisterReceiver(timerDone);
    }

    // ---------------------------------------------------------------- UI

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(20);
        root.setPadding(p, dp(36), p, p);
        scroll.addView(root);

        TextView title = text(getString(R.string.app_name), 30, TEXT, true);
        title.setOnLongClickListener(v -> { askHost(); return true; });
        root.addView(title);
        status = text(getString(R.string.connecting), 14, MUTED, false);
        status.setOnClickListener(v -> askHost());
        root.addView(status);
        space(root, 20);

        // Room temperature
        LinearLayout tempCard = card(root);
        currentTemp = text("— °C", 44, TEXT, true);
        currentTemp.setGravity(Gravity.CENTER);
        tempCard.addView(currentTemp);
        TextView lbl = text(getString(R.string.room_temperature), 13, MUTED, false);
        lbl.setGravity(Gravity.CENTER);
        tempCard.addView(lbl);
        space(root, 14);

        // Big buttons: power and fan only
        LinearLayout big = row(root);
        power = button(getString(R.string.turn_on), v -> togglePower());
        fanOnly = button(getString(R.string.fan_only), v -> send("mode", "FAN_ONLY"));
        big.addView(power, weight(dp(72)));
        big.addView(gap());
        big.addView(fanOnly, weight(dp(72)));
        space(root, 14);

        // Off timer
        LinearLayout tmCard = card(root);
        LinearLayout tmHead = new LinearLayout(this);
        tmHead.setOrientation(LinearLayout.HORIZONTAL);
        tmHead.setGravity(Gravity.CENTER_VERTICAL);
        tmHead.addView(label(getString(R.string.off_timer)), weight(LinearLayout.LayoutParams.WRAP_CONTENT));
        timerCancel = text(getString(R.string.cancel), 14, OFF_RED, true);
        timerCancel.setPadding(dp(12), 0, 0, dp(10));
        timerCancel.setOnClickListener(v -> { OffTimer.cancel(this); renderTimer(); });
        tmHead.addView(timerCancel);
        tmCard.addView(tmHead);
        timerInfo = text("", 15, TEXT, true);
        timerInfo.setPadding(0, 0, 0, dp(10));
        tmCard.addView(timerInfo);
        LinearLayout tr0 = row(tmCard);
        String[] tl = {"2 s", "30 min", "1 h", "2 h", getString(R.string.timer_custom)};
        long[] tv = {2_000L, 30 * 60_000L, 60 * 60_000L, 120 * 60_000L, -1};
        for (int i = 0; i < tl.length; i++) {
            final long ms = tv[i];
            Button bt = button(tl[i], v -> { if (ms < 0) askTimer(); else startTimer(ms); });
            if (i > 0) tr0.addView(gap());
            tr0.addView(bt, weight(dp(48)));
        }
        space(root, 14);

        // Mode
        LinearLayout modeCard = card(root);
        modeCard.addView(label(getString(R.string.mode)));
        LinearLayout r1 = row(modeCard), r2 = row(modeCard);
        for (int i = 0; i < MODE_KEYS.length; i++) {
            String key = MODE_KEYS[i];
            Button bt = button(getString(MODE_NAMES[i]), v -> send("mode", key));
            modeButtons.put(key, bt);
            LinearLayout r = i < 3 ? r1 : r2;
            if (r.getChildCount() > 0) r.addView(gap());
            r.addView(bt, weight(dp(52)));
        }
        space(root, 14);

        // Target temperature
        LinearLayout tCard = card(root);
        tCard.addView(label(getString(R.string.target_temperature)));
        LinearLayout tr = row(tCard);
        Button minus = button("–", v -> changeTemp(-1));
        Button plus = button("+", v -> changeTemp(1));
        targetTemp = text("—", 32, TEXT, true);
        targetTemp.setGravity(Gravity.CENTER);
        tr.addView(minus, new LinearLayout.LayoutParams(dp(72), dp(60)));
        tr.addView(targetTemp, weight(dp(60)));
        tr.addView(plus, new LinearLayout.LayoutParams(dp(72), dp(60)));
        space(root, 14);

        // Fan speed
        buttonCard(root, R.string.fan_speed, FAN_KEYS, FAN_NAMES, "fan_mode", fanButtons);
        space(root, 14);

        // Louver
        buttonCard(root, R.string.louver, SWING_KEYS, SWING_NAMES, "swing_mode", swingButtons);
        space(root, 14);

        // Usage history
        LinearLayout hCard = card(root);
        hCard.addView(label(getString(R.string.history)));
        LinearLayout rr = row(hCard);
        int[] rn = {R.string.range_24h, R.string.range_month, R.string.range_year};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            rangeButtons[i] = button(getString(rn[i]), v -> { range = idx; loadHistory(); });
            if (i > 0) rr.addView(gap());
            rr.addView(rangeButtons[i], weight(dp(44)));
        }
        histTotal = text("", 22, TEXT, true);
        histTotal.setPadding(0, dp(14), 0, 0);
        hCard.addView(histTotal);
        histDetail = text(getString(R.string.tap_bar), 13, MUTED, false);
        histDetail.setPadding(0, dp(2), 0, dp(8));
        hCard.addView(histDetail);
        chart = new UsageChart(this);
        chart.setOnSelect(this::showBucket);
        hCard.addView(chart, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(200)));
        legend = new LinearLayout(this);
        legend.setOrientation(LinearLayout.VERTICAL);
        legend.setPadding(0, dp(12), 0, 0);
        hCard.addView(legend);
        space(root, 24);

        render();
        return scroll;
    }

    private void buttonCard(LinearLayout root, int title, String[] keys, int[] names, String setting,
                            Map<String, Button> into) {
        LinearLayout c = card(root);
        c.addView(label(getString(title)));
        LinearLayout r = row(c);
        for (int i = 0; i < keys.length; i++) {
            String key = keys[i];
            Button bt = button(getString(names[i]), v -> send(setting, key));
            into.put(key, bt);
            if (r.getChildCount() > 0) r.addView(gap());
            r.addView(bt, weight(dp(52)));
        }
    }

    private void render() {
        boolean on = !"OFF".equals(mode);
        power.setText(on ? R.string.turn_off : R.string.turn_on);
        paint(power, on ? OFF_RED : ACCENT);
        paint(fanOnly, "FAN_ONLY".equals(mode) ? FAN : BTN);
        for (Map.Entry<String, Button> e : modeButtons.entrySet())
            paint(e.getValue(), e.getKey().equals(mode) ? ("FAN_ONLY".equals(mode) ? FAN : ACCENT) : BTN);
        for (Map.Entry<String, Button> e : fanButtons.entrySet())
            paint(e.getValue(), e.getKey().equalsIgnoreCase(fanMode) && on ? ACCENT : BTN);
        for (Map.Entry<String, Button> e : swingButtons.entrySet())
            paint(e.getValue(), e.getKey().equalsIgnoreCase(swingMode) && on ? ACCENT : BTN);
        targetTemp.setText(Double.isNaN(target) ? "—" : String.format(Locale.US, "%.0f °C", target));
    }

    // ---------------------------------------------------------------- actions

    private void togglePower() {
        if ("OFF".equals(mode)) send("mode", lastOnMode);
        else send("mode", "OFF");
    }

    private void changeTemp(int delta) {
        if (Double.isNaN(target)) return;
        double t = Math.max(16, Math.min(30, Math.round(target) + delta));
        target = t;
        render();
        send("target_temperature", String.format(Locale.US, "%.0f", t));
    }

    private void send(String key, String value) {
        if ("mode".equals(key)) {
            mode = value;
            if (!"OFF".equals(value)) {
                lastOnMode = value;
                prefs.edit().putString("lastOnMode", value).apply();
            }
        } else if ("fan_mode".equals(key)) fanMode = value;
        else if ("swing_mode".equals(key)) swingMode = value;
        render();
        io.execute(() -> {
            try {
                Climate.from(this).set(key, value);
                ui.postDelayed(this::refresh, 600);
            } catch (Exception e) {
                ui.post(() -> setStatus(getString(R.string.send_failed, e.getMessage()), true));
            }
        });
    }

    private void refresh() {
        if (searching) return;
        if (Climate.needsSetup(this)) { setStatus(getString(R.string.setup_needed), true); return; }
        io.execute(() -> {
            Climate.Backend b = Climate.from(this);
            try {
                JSONObject j = b.state();
                ui.post(() -> apply(j, b.label(this)));
            } catch (Exception e) {
                ui.post(() -> setStatus(getString(R.string.no_connection, b.label(this)), true));
            }
        });
    }

    private void apply(JSONObject j, String label) {
        mode = j.optString("mode", mode).toUpperCase(Locale.ROOT);
        fanMode = j.optString("fan_mode", fanMode).toUpperCase(Locale.ROOT);
        swingMode = j.optString("swing_mode", swingMode).toUpperCase(Locale.ROOT);
        double t = j.optDouble("target_temperature", Double.NaN);
        if (!Double.isNaN(t)) target = t;
        double c = j.optDouble("current_temperature", Double.NaN);
        currentTemp.setText(Double.isNaN(c) ? "— °C" : String.format(Locale.getDefault(), "%.0f °C", c));
        if (!Double.isNaN(c) && !j.optBoolean("no_ac")) {
            final String m = mode;
            final long ts = System.currentTimeMillis();
            hio.execute(() -> UsageDb.get(this).record(m, ts));
        }
        if (j.optBoolean("no_ac")) setStatus(getString(R.string.ac_not_responding, label), true);
        else setStatus(getString(R.string.connected, label), false);
        render();
    }

    // ---------------------------------------------------------------- dongle discovery

    /** First start: look for the dongle on the Wi-Fi subnet, otherwise open the settings. */
    private void autoDiscover() {
        searching = true;
        setStatus(getString(R.string.searching_dongle), false);
        new Thread(() -> {
            String ip = Climate.discover(this);
            ui.post(() -> {
                searching = false;
                if (ip != null) {
                    prefs.edit().putString("backend", Climate.HAIER).putString("haier_host", ip).apply();
                    setStatus(getString(R.string.dongle_found, ip), false);
                    refresh();
                } else {
                    setStatus(getString(R.string.setup_needed), true);
                    askHost();
                }
            });
        }).start();
    }

    // ---------------------------------------------------------------- usage history (local database)

    private void loadHistory() {
        if (chart == null) return;
        for (int i = 0; i < 3; i++) paint(rangeButtons[i], i == range ? ACCENT : BTN);
        histTotal.setText(R.string.loading);
        final int r = range;
        final Locale loc = Locale.getDefault();
        hio.execute(() -> {
            try {
                java.time.ZoneId zone = java.time.ZoneId.systemDefault();
                java.time.ZonedDateTime now = java.time.ZonedDateTime.now(zone);
                int n;
                java.time.ZonedDateTime start;
                if (r == 0) { n = 24; start = now.truncatedTo(java.time.temporal.ChronoUnit.HOURS).minusHours(23); }
                else if (r == 1) { n = 30; start = now.toLocalDate().minusDays(29).atStartOfDay(zone); }
                else { n = 12; start = now.toLocalDate().withDayOfMonth(1).minusMonths(11).atStartOfDay(zone); }

                long[] edges = new long[n + 1];
                String[] lab = new String[n], full = new String[n];
                for (int i = 0; i <= n; i++) {
                    java.time.ZonedDateTime t = r == 0 ? start.plusHours(i) : r == 1 ? start.plusDays(i) : start.plusMonths(i);
                    edges[i] = t.toInstant().toEpochMilli();
                    if (i < n) {
                        String mon = t.getMonth().getDisplayName(TextStyle.SHORT_STANDALONE, loc);
                        if (r == 0) { lab[i] = String.format(Locale.US, "%02d", t.getHour()); full[i] = String.format(Locale.US, "%02d:00–%02d:00", t.getHour(), (t.getHour() + 1) % 24); }
                        else if (r == 1) { lab[i] = String.valueOf(t.getDayOfMonth()); full[i] = t.getDayOfMonth() + " " + mon; }
                        else { lab[i] = mon; full[i] = mon + " " + t.getYear(); }
                    }
                }
                long nowMs = System.currentTimeMillis();
                double[][] vals = new double[n][H_KEYS.length];

                for (UsageDb.Interval iv : UsageDb.get(this).between(edges[0], nowMs)) {
                    int m = java.util.Arrays.asList(H_KEYS).indexOf(iv.mode);
                    if (m < 0) continue;
                    long a = Math.max(edges[0], iv.start), b = Math.min(nowMs, iv.end);
                    for (int i = 0; i < n && b > a; i++) {
                        long o = Math.min(b, edges[i + 1]) - Math.max(a, edges[i]);
                        if (o > 0) vals[i][m] += o / 3_600_000.0;
                    }
                }
                ui.post(() -> {
                    if (r != range) return;
                    histValues = vals; histFullLabels = full;
                    chart.setData(vals, lab, H_COLORS, r == 0 ? 6 : r == 1 ? 5 : 1);
                    renderLegend();
                });
            } catch (Exception ex) {
                ui.post(() -> {
                    histTotal.setText(R.string.history_failed);
                    histDetail.setText(String.valueOf(ex.getMessage()));
                });
            }
        });
    }

    static String hours(double h) {
        if (h < 1) return Math.round(h * 60) + " min";
        return String.format(Locale.getDefault(), h < 10 ? "%.1f h" : "%.0f h", h);
    }

    private void renderLegend() {
        double[] tot = new double[H_KEYS.length];
        double all = 0;
        for (double[] b : histValues) for (int m = 0; m < tot.length; m++) { tot[m] += b[m]; all += b[m]; }
        int[] per = {R.string.period_24h, R.string.period_30d, R.string.period_12m};
        histTotal.setText(getString(R.string.running_for, hours(all)));
        histDetail.setText(getString(R.string.period_hint, getString(per[range])));
        legend.removeAllViews();
        for (int m = 0; m < H_KEYS.length; m++) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, dp(5), 0, dp(5));
            View sw = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setColor(H_COLORS[m]);
            g.setCornerRadius(dp(3));
            sw.setBackground(g);
            r.addView(sw, new LinearLayout.LayoutParams(dp(12), dp(12)));
            TextView name = text(getString(H_NAMES[m]), 14, TEXT, false);
            name.setPadding(dp(10), 0, 0, 0);
            r.addView(name, weight(LinearLayout.LayoutParams.WRAP_CONTENT));
            String pct = all > 0 ? Math.round(100 * tot[m] / all) + "%" : "–";
            TextView val = text(hours(tot[m]) + "   " + pct, 14, tot[m] > 0 ? TEXT : MUTED, false);
            r.addView(val);
            legend.addView(r);
        }
    }

    private void showBucket(int i) {
        if (i >= histValues.length) return;
        StringBuilder sb = new StringBuilder(histFullLabels[i]).append(": ");
        double t = 0;
        boolean any = false;
        for (int m = 0; m < H_KEYS.length; m++) {
            double v = histValues[i][m];
            t += v;
            if (v > 0) { sb.append(any ? ", " : "").append(getString(H_NAMES[m])).append(" ").append(hours(v)); any = true; }
        }
        if (!any) sb.append(getString(R.string.bucket_off));
        histTotal.setText(getString(R.string.running_for, hours(t)));
        histDetail.setText(sb.toString());
    }

    // ---------------------------------------------------------------- off timer

    private TextView timerInfo, timerCancel;

    private final Runnable timerTick = new Runnable() {
        @Override public void run() {
            renderTimer();
            if (polling && OffTimer.at(MainActivity.this) > 0) ui.postDelayed(this, 1000);
        }
    };

    private final android.content.BroadcastReceiver timerDone = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, android.content.Intent i) {
            renderTimer();
            refresh();
        }
    };

    private void startTimer(long ms) {
        if ("OFF".equals(mode)) {
            new AlertDialog.Builder(this).setMessage(R.string.timer_ac_off)
                    .setPositiveButton(R.string.ok, null).show();
            return;
        }
        OffTimer.start(this, ms);
        ui.removeCallbacks(timerTick);
        ui.post(timerTick);
    }

    private void askTimer() {
        EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_NUMBER);
        in.setHint(R.string.minutes);
        new AlertDialog.Builder(this)
                .setTitle(R.string.timer_dialog_title)
                .setView(in)
                .setPositiveButton(R.string.set, (d, w) -> {
                    try {
                        long min = Long.parseLong(in.getText().toString().trim());
                        if (min > 0) startTimer(min * 60_000L);
                    } catch (NumberFormatException ignored) { }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void renderTimer() {
        if (timerInfo == null) return;
        long at = OffTimer.at(this);
        long left = at - System.currentTimeMillis();
        if (at <= 0) {
            timerInfo.setText(R.string.timer_not_set);
            timerInfo.setTextColor(MUTED);
            timerCancel.setVisibility(View.GONE);
            return;
        }
        String when = android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(at));
        String in;
        if (left <= 0) in = getString(R.string.timer_now);
        else if (left < 60_000) in = getString(R.string.timer_in_s, (int) ((left + 999) / 1000));
        else {
            int m = (int) ((left + 59_999) / 60_000);
            in = m >= 60 ? getString(R.string.timer_in_h_min, m / 60, m % 60) : getString(R.string.timer_in_min, m);
        }
        timerInfo.setText(getString(R.string.timer_at, when, in));
        timerInfo.setTextColor(TEXT);
        timerCancel.setVisibility(View.VISIBLE);
    }

    // ---------------------------------------------------------------- connection settings

    private void askHost() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(text(getString(R.string.connection), 13, MUTED, false));
        RadioGroup group = new RadioGroup(this);
        RadioButton rHaier = new RadioButton(this);
        rHaier.setText(R.string.backend_haier);
        rHaier.setId(View.generateViewId());
        RadioButton rEsp = new RadioButton(this);
        rEsp.setText(R.string.backend_esp);
        rEsp.setId(View.generateViewId());
        group.addView(rHaier);
        group.addView(rEsp);
        group.check(Climate.HAIER.equals(prefs.getString("backend", Climate.HAIER)) ? rHaier.getId() : rEsp.getId());
        box.addView(group);

        box.addView(text(getString(R.string.haier_address), 13, MUTED, false));
        EditText haier = new EditText(this);
        haier.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        haier.setHint(R.string.ip_hint);
        haier.setText(prefs.getString("haier_host", ""));
        box.addView(haier);
        Button find = new Button(this);
        find.setText(R.string.find_dongle);
        find.setAllCaps(false);
        TextView findInfo = text("", 13, MUTED, false);
        find.setOnClickListener(v -> {
            find.setEnabled(false);
            findInfo.setText(R.string.searching);
            new Thread(() -> {
                String ip = Climate.discover(this);
                ui.post(() -> {
                    find.setEnabled(true);
                    if (ip != null) {
                        haier.setText(ip);
                        group.check(rHaier.getId());
                        findInfo.setText(getString(R.string.dongle_found, ip));
                    } else {
                        findInfo.setText(R.string.dongle_not_found);
                    }
                });
            }).start();
        });
        box.addView(find);
        box.addView(findInfo);

        box.addView(text(getString(R.string.esp_address), 13, MUTED, false));
        EditText esp = new EditText(this);
        esp.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        esp.setText(prefs.getString("host", ""));
        box.addView(esp);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings)
                .setView(sv)
                .setPositiveButton(R.string.save, (d, w) -> {
                    prefs.edit()
                            .putString("backend", group.getCheckedRadioButtonId() == rHaier.getId() ? Climate.HAIER : Climate.ESP)
                            .putString("host", esp.getText().toString().trim())
                            .putString("haier_host", haier.getText().toString().trim())
                            .apply();
                    setStatus(getString(R.string.connecting), false);
                    refresh();
                    loadHistory();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void setStatus(String s, boolean err) {
        status.setText(s);
        status.setTextColor(err ? OFF_RED : MUTED);
    }

    // ---------------------------------------------------------------- view helpers

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 13, MUTED, false);
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button bt = new Button(this);
        bt.setText(s);
        bt.setAllCaps(false);
        bt.setTextSize(14);
        bt.setTextColor(TEXT);
        bt.setStateListAnimator(null);
        bt.setSingleLine(true);
        bt.setMinWidth(0);
        bt.setMinimumWidth(0);
        bt.setPadding(dp(2), 0, dp(2), 0);
        bt.setOnClickListener(l);
        paint(bt, BTN);
        return bt;
    }

    private void paint(View v, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(14));
        v.setBackground(g);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(16));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(18));
        c.setBackground(g);
        parent.addView(c);
        return c;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        if (parent.getChildCount() > 1) r.setPadding(0, dp(8), 0, 0);
        parent.addView(r);
        return r;
    }

    private LinearLayout.LayoutParams weight(int h) { return new LinearLayout.LayoutParams(0, h, 1f); }

    private View gap() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        return v;
    }

    private void space(LinearLayout parent, int h) {
        if (h <= 0) return;
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(h)));
        parent.addView(v);
    }
}
