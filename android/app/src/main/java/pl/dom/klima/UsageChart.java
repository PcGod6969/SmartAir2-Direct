package pl.dom.klima;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Stacked bar chart of running time per mode.
 * values[bucket][mode] in hours. Tapping a bar selects it and calls the listener.
 */
public class UsageChart extends View {

    public interface OnSelect { void onSelect(int bucket); }

    private static final int GRID = Color.rgb(52, 56, 63);
    private static final int AXIS_TEXT = Color.rgb(140, 146, 156);
    private static final int SURFACE = Color.rgb(30, 33, 38);
    private static final int HILITE = Color.argb(36, 255, 255, 255);

    private double[][] values = new double[0][0];
    private String[] labels = new String[0];
    private int[] colors = new int[0];
    private int labelEvery = 1;
    private int selected = -1;
    private OnSelect listener;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public UsageChart(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        text.setColor(AXIS_TEXT);
        text.setTextSize(11 * d);
        line.setColor(GRID);
        line.setStrokeWidth(1 * d);
    }

    public void setData(double[][] values, String[] labels, int[] colors, int labelEvery) {
        this.values = values;
        this.labels = labels;
        this.colors = colors;
        this.labelEvery = Math.max(1, labelEvery);
        this.selected = -1;
        invalidate();
    }

    public void setOnSelect(OnSelect l) { listener = l; }

    private double total(int b) {
        double t = 0;
        for (double v : values[b]) t += v;
        return t;
    }

    /** Round axis maximum (1, 1.2, 1.5, 2, 2.5 … × 10^n). */
    private static double niceMax(double v) {
        if (v <= 0) return 1;
        double p = Math.pow(10, Math.floor(Math.log10(v)));
        for (double m : new double[]{1, 1.2, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10}) if (m * p >= v) return m * p;
        return 10 * p;
    }

    private static String fmt(double h) {
        if (h >= 10 || h == Math.floor(h)) return String.valueOf((int) Math.round(h)) + " h";
        return String.format(java.util.Locale.getDefault(), "%.1f h", h);
    }

    private float left, right, top, bottom;

    @Override
    protected void onDraw(Canvas c) {
        int n = values.length;
        left = 40 * d; right = getWidth() - 4 * d; top = 8 * d; bottom = getHeight() - 22 * d;
        double max = 0;
        for (int i = 0; i < n; i++) max = Math.max(max, total(i));
        double top_ = niceMax(max);

        // recessive grid: 0, half, max
        text.setTextAlign(Paint.Align.RIGHT);
        for (int g = 0; g <= 2; g++) {
            double v = top_ * g / 2;
            float y = (float) (bottom - (bottom - top) * v / top_);
            c.drawLine(left, y, right, y, line);
            c.drawText(fmt(v), left - 6 * d, y + 4 * d, text);
        }
        if (n == 0) return;

        float slot = (right - left) / n;
        float bw = Math.max(2 * d, Math.min(slot * 0.68f, 28 * d));
        float gap = 2 * d;
        float r = Math.min(4 * d, bw / 2);

        for (int i = 0; i < n; i++) {
            float cx = left + slot * (i + 0.5f);
            if (i == selected) {
                fill.setColor(HILITE);
                c.drawRoundRect(new RectF(cx - slot / 2, top, cx + slot / 2, bottom), 6 * d, 6 * d, fill);
            }
            float y = bottom;
            int last = -1;
            for (int m = 0; m < values[i].length; m++) if (values[i][m] > 0) last = m;
            for (int m = 0; m < values[i].length; m++) {
                double v = values[i][m];
                if (v <= 0) continue;
                float h = (float) ((bottom - top) * v / top_);
                float y0 = y - h;
                float segTop = y0 + (m == last ? 0 : gap / 2);
                float segBot = y - (y == bottom ? 0 : gap / 2);
                if (segBot - segTop < 1) { segTop = segBot - 1; }
                fill.setColor(colors[m]);
                if (m == last) {
                    // only the data end (top of the bar) is rounded
                    Path p = new Path();
                    float rr = Math.min(r, (segBot - segTop) / 2);
                    p.addRoundRect(new RectF(cx - bw / 2, segTop, cx + bw / 2, segBot),
                            new float[]{rr, rr, rr, rr, 0, 0, 0, 0}, Path.Direction.CW);
                    c.drawPath(p, fill);
                } else {
                    c.drawRect(cx - bw / 2, segTop, cx + bw / 2, segBot, fill);
                }
                y = y0;
            }
            if (i % labelEvery == 0 || i == selected) {
                text.setTextAlign(Paint.Align.CENTER);
                text.setColor(i == selected ? Color.rgb(236, 238, 241) : AXIS_TEXT);
                c.drawText(labels[i], cx, getHeight() - 6 * d, text);
                text.setColor(AXIS_TEXT);
            }
        }
        // baseline
        line.setColor(Color.rgb(80, 86, 96));
        c.drawLine(left, bottom, right, bottom, line);
        line.setColor(GRID);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int n = values.length;
        if (n == 0) return false;
        if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
            getParent().requestDisallowInterceptTouchEvent(true);
            float slot = (right - left) / n;
            int i = (int) Math.floor((e.getX() - left) / slot);
            i = Math.max(0, Math.min(n - 1, i));
            if (i != selected) {
                selected = i;
                invalidate();
                if (listener != null) listener.onSelect(i);
            }
            return true;
        }
        return super.onTouchEvent(e);
    }
}
