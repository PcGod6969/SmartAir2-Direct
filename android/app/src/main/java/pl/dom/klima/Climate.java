package pl.dom.klima;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Arrays;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Talks to the air conditioner, either through the stock Haier KZW-W002 Wi-Fi dongle
 * (local TCP, port 56800) or through an ESPHome device (web_server REST API).
 * State is always returned in the ESPHome JSON shape: mode, fan_mode, swing_mode,
 * current_temperature, target_temperature (upper-case values, e.g. FAN_ONLY).
 */
public final class Climate {

    public interface Backend {
        JSONObject state() throws Exception;
        void set(String key, String value) throws Exception;
        /** Short human-readable name of the connection, e.g. "Haier dongle • <address>". */
        String label(Context c);
    }

    public static final String ESP = "esp", HAIER = "haier";
    public static final int HAIER_PORT = 56800;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("klima", Context.MODE_PRIVATE);
    }

    public static Backend from(Context c) {
        SharedPreferences p = prefs(c);
        if (HAIER.equals(p.getString("backend", HAIER))) return new HaierBackend(p.getString("haier_host", ""));
        return new EspBackend(p.getString("host", ""));
    }

    /** True when the selected connection has no address yet (first start). */
    public static boolean needsSetup(Context c) {
        SharedPreferences p = prefs(c);
        String key = HAIER.equals(p.getString("backend", HAIER)) ? "haier_host" : "host";
        return p.getString(key, "").isEmpty();
    }

    // ================================================================ discovery

    /**
     * Scans the phone's Wi-Fi subnet (/24 around the phone's address) for a Haier dongle:
     * a host that accepts TCP 56800 and sends a valid status frame. Returns its IP or null.
     * Blocking; call off the UI thread.
     */
    public static String discover(Context c) {
        String base = subnetBase(c);
        if (base == null) return null;
        ExecutorService pool = Executors.newFixedThreadPool(48);
        try {
            ExecutorCompletionService<String> cs = new ExecutorCompletionService<>(pool);
            for (int i = 1; i <= 254; i++) {
                final String ip = base + i;
                cs.submit(() -> probe(ip) ? ip : null);
            }
            for (int i = 1; i <= 254; i++) {
                java.util.concurrent.Future<String> f = cs.poll(8, TimeUnit.SECONDS);
                if (f == null) break;
                String ip = f.get();
                if (ip != null) return ip;
            }
            return null;
        } catch (Exception e) {
            return null;
        } finally {
            pool.shutdownNow();
        }
    }

    private static boolean probe(String ip) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, HAIER_PORT), 500);
        } catch (Exception e) {
            return false;
        }
        synchronized (HaierBackend.LOCK) {   // the dongle serves one connection at a time
            try (HaierBackend.Session ignored = new HaierBackend.Session(ip)) {
                return true;   // the dongle answered with a valid status frame
            } catch (Exception e) {
                return false;
            }
        }
    }

    /**
     * "a.b.c." for a phone at a.b.c.d, or null without an IPv4 network.
     * Prefers the Wi-Fi network, so an active VPN does not hide the home subnet.
     */
    @SuppressWarnings("deprecation")
    private static String subnetBase(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        java.util.List<Network> nets = new java.util.ArrayList<>();
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            if (nc == null || nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;   // a VPN also reports Wi-Fi
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) nets.add(0, n);
            else if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) nets.add(n);
        }
        for (Network n : nets) {
            LinkProperties lp = cm.getLinkProperties(n);
            if (lp == null) continue;
            for (LinkAddress la : lp.getLinkAddresses()) {
                if (la.getAddress() instanceof Inet4Address && !la.getAddress().isLoopbackAddress()) {
                    String a = la.getAddress().getHostAddress();
                    return a.substring(0, a.lastIndexOf('.') + 1);
                }
            }
        }
        return null;
    }

    // ================================================================ ESPHome

    static final class EspBackend implements Backend {
        private final String host;
        private static String entity;

        EspBackend(String host) { this.host = host; }

        @Override public String label(Context c) { return c.getString(R.string.label_esp, host); }

        @Override public JSONObject state() throws Exception {
            if (host.isEmpty()) throw new Exception("no address");
            JSONObject j = new JSONObject(http("GET", "/climate/" + entity()));
            // ESPHome reports "NA" when the AC does not answer the ESP
            if ("NA".equals(j.optString("current_temperature"))) j.put("no_ac", true);
            return j;
        }

        @Override public void set(String key, String value) throws Exception {
            if (host.isEmpty()) throw new Exception("no address");
            http("POST", "/climate/" + entity() + "/set?" + key + "=" + URLEncoder.encode(value, "UTF-8"));
        }

        /** Newer ESPHome addresses the entity by name ("Klima"), older by object_id ("klima"). */
        private String entity() throws Exception {
            if (entity != null) return entity;
            for (String cand : new String[]{"Klima", "klima"}) {
                try { http("GET", "/climate/" + cand); entity = cand; return cand; }
                catch (Exception ignored) { }
            }
            throw new Exception("device not responding");
        }

        private String http(String method, String path) throws Exception {
            HttpURLConnection c = (HttpURLConnection) new URL("http://" + host + path).openConnection();
            c.setConnectTimeout(2500);
            c.setReadTimeout(4000);
            c.setRequestMethod(method);
            if ("POST".equals(method)) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(0);
                c.getOutputStream().close();
            }
            try {
                int code = c.getResponseCode();
                if (code >= 400) { entity = null; throw new Exception("HTTP " + code); }
                return readAll(c.getInputStream());
            } finally { c.disconnect(); }
        }
    }

    // ================================================================ Haier KZW-W002 (SmartAir2 over TCP)

    /**
     * See docs/PROTOCOL.md. Envelope: 4-byte header (00 00 27 14 to the dongle, 00 00 27 15 from it),
     * 36 zero bytes, 12-byte ASCII MAC of the dongle, 27 zero bytes, 1 length byte, then the
     * Haier frame FF FF len ... checksum. The dongle sends the current state right after connecting.
     * Payload bytes are named sNN after their position in the Haier frame (s10..s33).
     */
    static final class HaierBackend implements Backend {
        private static final Object LOCK = new Object();   // the dongle serves one connection at a time
        private static final int HDR = 80;
        private static final String[] MODES = {"HEAT_COOL", "COOL", "HEAT", "FAN_ONLY", "DRY"};
        private static final String[] FANS = {"HIGH", "MEDIUM", "LOW", "AUTO"};

        private final String host;

        HaierBackend(String host) { this.host = host; }

        @Override public String label(Context c) { return c.getString(R.string.label_haier, host); }

        @Override public JSONObject state() throws Exception {
            if (host.isEmpty()) throw new Exception("no address");
            synchronized (LOCK) {
                try (Session s = new Session(host)) {
                    return toJson(s.status);
                }
            }
        }

        @Override public void set(String key, String value) throws Exception {
            if (host.isEmpty()) throw new Exception("no address");
            synchronized (LOCK) {
                try (Session s = new Session(host)) {
                    if ("mode".equals(key) && "OFF".equals(value)) {
                        s.send(frame(0x01, new byte[]{0x4D, 0x03}, new byte[0]));   // power off
                        s.readStatus(2500);
                        return;
                    }
                    if ("mode".equals(key) && (s.status[27 - 10] & 0x01) == 0) {
                        // the control frame alone does not power the AC on: send POWER ON first
                        s.send(frame(0x01, new byte[]{0x4D, 0x02}, new byte[0]));
                        s.readStatus(2500);
                        Thread.sleep(500);
                    }
                    byte[] p = Arrays.copyOf(s.status, 24);   // control payload = last state, s10..s33
                    p[14 - 10] = 0x00;
                    switch (key) {
                        case "mode": {
                            int m = Arrays.asList(MODES).indexOf(value);
                            if (m < 0) throw new Exception("unknown mode " + value);
                            p[21 - 10] = (byte) m;
                            p[27 - 10] |= 0x01;                // power on
                            if (m == 3 && (p[23 - 10] & 0xFF) == 3) p[23 - 10] = 0x02; // fan-only has no auto speed
                            break;
                        }
                        case "fan_mode": {
                            int f = Arrays.asList(FANS).indexOf(value);
                            if (f < 0) throw new Exception("unknown fan speed " + value);
                            p[23 - 10] = (byte) f;
                            break;
                        }
                        case "swing_mode": {
                            // Verified on the unit: s25 0 = still, 1 = up-down swing.
                            // DOWN = s25 0 + s29 0x11: louver fixed fully down. Any other value clears those s29 bits.
                            p[25 - 10] = (byte) ("VERTICAL".equals(value) ? 1 : 0);
                            p[29 - 10] = (byte) ((p[29 - 10] & ~0x19) | ("DOWN".equals(value) ? 0x11 : 0));
                            break;
                        }
                        case "target_temperature": {
                            int t = Math.round(Float.parseFloat(value));
                            p[33 - 10] = (byte) (Math.max(16, Math.min(30, t)) - 16);
                            break;
                        }
                        default: throw new Exception("unsupported: " + key);
                    }
                    s.send(frame(0x01, new byte[]{0x4D, 0x5F}, p));
                    s.readStatus(2500);
                }
            }
        }

        private static JSONObject toJson(byte[] p) throws Exception {
            boolean power = (p[27 - 10] & 0x01) != 0;   // s27 bit 0 = running
            int m = p[21 - 10] & 0xFF, f = p[23 - 10] & 0xFF, sw = p[25 - 10] & 0xFF;
            // s25 = 3 ("both") moves only up-down on units without a left-right motor
            String swing = sw == 1 || sw == 3 ? "VERTICAL" : (p[29 - 10] & 0x10) != 0 ? "DOWN" : "OFF";
            JSONObject j = new JSONObject();
            j.put("mode", !power ? "OFF" : m < MODES.length ? MODES[m] : "HEAT_COOL");
            j.put("fan_mode", f < FANS.length ? FANS[f] : "AUTO");
            j.put("swing_mode", swing);
            j.put("current_temperature", p[11 - 10] & 0xFF);
            j.put("target_temperature", (p[33 - 10] & 0xFF) + 16);
            return j;
        }

        private static byte[] frame(int type, byte[] sub, byte[] payload) {
            int n = 1 + 6 + 1 + sub.length + payload.length;   // len, 00x5 01, type, subcommand, payload
            byte[] f = new byte[2 + n + 1];
            f[0] = (byte) 0xFF; f[1] = (byte) 0xFF;
            f[2] = (byte) n;
            f[8] = 0x01;
            f[9] = (byte) type;
            System.arraycopy(sub, 0, f, 10, sub.length);
            System.arraycopy(payload, 0, f, 10 + sub.length, payload.length);
            int sum = 0;
            for (int i = 2; i < 2 + n; i++) sum += f[i] & 0xFF;
            f[2 + n] = (byte) sum;
            return f;
        }

        /** One connection to the dongle; reads the status frame it sends right after connecting. */
        static final class Session implements AutoCloseable {
            final Socket sock = new Socket();
            InputStream in;
            OutputStream out;
            byte[] mac;
            byte[] status;   // 24 bytes: s10..s33
            private final ByteArrayOutputStream buf = new ByteArrayOutputStream();

            Session(String host) throws Exception {
                try {
                    sock.connect(new InetSocketAddress(host, HAIER_PORT), 3000);
                    in = sock.getInputStream();
                    out = sock.getOutputStream();
                    if (!readStatus(3000)) {
                        send(frame(0x01, new byte[]{0x4D, 0x01}, new byte[0]));   // status request
                        if (!readStatus(3000)) throw new Exception("the AC is not responding");
                    }
                } catch (Exception e) {
                    close();
                    throw e;
                }
            }

            void send(byte[] haier) throws Exception {
                if (mac == null) throw new Exception("dongle MAC unknown");
                byte[] e = new byte[HDR + haier.length];
                e[2] = 0x27; e[3] = 0x14;
                System.arraycopy(mac, 0, e, 40, 12);
                e[79] = (byte) haier.length;
                System.arraycopy(haier, 0, e, HDR, haier.length);
                out.write(e);
                out.flush();
            }

            /** Reads envelopes until the first status frame (len 0x22) or until the time runs out. */
            boolean readStatus(int ms) throws Exception {
                long end = System.currentTimeMillis() + ms;
                byte[] tmp = new byte[2048];
                boolean got = false;
                while (System.currentTimeMillis() < end) {
                    byte[] b = buf.toByteArray();
                    int off = 0;
                    while (b.length - off >= HDR && b.length - off >= HDR + (b[off + 79] & 0xFF)) {
                        int total = HDR + (b[off + 79] & 0xFF);
                        if (mac == null) mac = Arrays.copyOfRange(b, off + 40, off + 52);
                        int h = off + HDR;
                        if (total >= HDR + 37 && (b[h] & 0xFF) == 0xFF && (b[h + 1] & 0xFF) == 0xFF
                                && (b[h + 2] & 0xFF) == 0x22 && checksumOk(b, h)) {
                            status = Arrays.copyOfRange(b, h + 12, h + 36);
                            got = true;
                        }
                        off += total;
                    }
                    buf.reset();
                    buf.write(b, off, b.length - off);
                    if (got) return true;
                    sock.setSoTimeout((int) Math.max(1, Math.min(500, end - System.currentTimeMillis())));
                    try {
                        int n = in.read(tmp);
                        if (n < 0) break;
                        buf.write(tmp, 0, n);
                    } catch (SocketTimeoutException ignored) { }
                }
                return got;
            }

            private static boolean checksumOk(byte[] b, int h) {
                int len = b[h + 2] & 0xFF, sum = 0;
                for (int i = h + 2; i < h + 2 + len; i++) sum += b[i] & 0xFF;
                return (sum & 0xFF) == (b[h + 2 + len] & 0xFF);
            }

            @Override public void close() { try { sock.close(); } catch (Exception ignored) { } }
        }
    }

    static String readAll(InputStream in) throws Exception {
        try (InputStream i = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = i.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private Climate() { }
}
