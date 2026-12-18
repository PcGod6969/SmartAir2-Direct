package pl.dom.klima;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Local usage log: time intervals [start, end) spent in a given mode.
 * Only running modes are stored (time switched off takes no space).
 */
public class UsageDb extends SQLiteOpenHelper {

    /** Gap between readings after which a mode change is not assumed to be continuous. */
    private static final long MAX_GAP_MS = 3 * 60_000L;

    private static UsageDb instance;

    public static synchronized UsageDb get(Context c) {
        if (instance == null) instance = new UsageDb(c.getApplicationContext());
        return instance;
    }

    private UsageDb(Context c) { super(c, "usage.db", null, 1); }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE iv (id INTEGER PRIMARY KEY, start INTEGER NOT NULL, end INTEGER NOT NULL, mode TEXT NOT NULL)");
        db.execSQL("CREATE INDEX iv_end ON iv(end)");
        db.execSQL("CREATE TABLE last (k INTEGER PRIMARY KEY CHECK (k = 0), t INTEGER, mode TEXT)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) { }

    /**
     * Records a mode reading taken at now. Same mode as before: the interval grows
     * (also across a gap, e.g. the phone was away and the mode did not change).
     * Different mode: a new interval; after a short gap it starts at the previous reading.
     */
    public synchronized void record(String rawMode, long now) {
        String mode = rawMode.toLowerCase(Locale.ROOT);
        SQLiteDatabase db = getWritableDatabase();
        long lastT = 0;
        String lastMode = null;
        try (Cursor c = db.rawQuery("SELECT t, mode FROM last WHERE k = 0", null)) {
            if (c.moveToFirst()) { lastT = c.getLong(0); lastMode = c.getString(1); }
        }
        if (lastMode != null && now <= lastT) return;
        db.beginTransaction();
        try {
            boolean on = !"off".equals(mode);
            if (lastMode != null && lastMode.equals(mode)) {
                if (on) db.execSQL("UPDATE iv SET end = ? WHERE id = (SELECT MAX(id) FROM iv)", new Object[]{now});
            } else {
                // The previous interval ends at the last reading (lastT). After a short gap the new
                // mode counts from lastT; after a long one (phone away) only from now.
                long from = (lastMode != null && now - lastT <= MAX_GAP_MS) ? lastT : now;
                if (on) {
                    ContentValues v = new ContentValues();
                    v.put("start", from);
                    v.put("end", now);
                    v.put("mode", mode);
                    db.insert("iv", null, v);
                }
            }
            ContentValues l = new ContentValues();
            l.put("k", 0);
            l.put("t", now);
            l.put("mode", mode);
            db.insertWithOnConflict("last", null, l, SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public static class Interval {
        public final long start, end;
        public final String mode;
        Interval(long s, long e, String m) { start = s; end = e; mode = m; }
    }

    public synchronized List<Interval> between(long from, long to) {
        List<Interval> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT start, end, mode FROM iv WHERE end > ? AND start < ? ORDER BY start",
                new String[]{String.valueOf(from), String.valueOf(to)})) {
            while (c.moveToNext()) out.add(new Interval(c.getLong(0), c.getLong(1), c.getString(2)));
        }
        return out;
    }
}
