package com.kshitij.accounttracker.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.domain.Money;

/** Grouped bars: two series per label (e.g. income vs spent for each of the last cycles). */
public class BarChartView extends View {
    private final Paint a = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint b = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private String[] labels = new String[0];
    private long[] sa = new long[0];
    private long[] sb = new long[0];

    public BarChartView(Context c) {
        this(c, null);
    }

    public BarChartView(Context c, AttributeSet attrs) {
        super(c, attrs);
        axis.setTextSize(px(11));
        axis.setColor(ContextCompat.getColor(c, R.color.text_secondary));
        grid.setColor(ContextCompat.getColor(c, R.color.divider));
        grid.setStrokeWidth(px(1));
    }

    private float px(float dp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics());
    }

    public void setData(String[] labels, long[] seriesA, long[] seriesB, int colorA, int colorB) {
        this.labels = labels;
        this.sa = seriesA;
        this.sb = seriesB;
        a.setColor(colorA);
        b.setColor(colorB);
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize((int) px(300), w), resolveSize((int) px(170), h));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int n = labels.length;
        if (n == 0) return;
        if (Money.masked()) {
            // Privacy mode: bar heights would reveal the hidden amounts.
            canvas.drawText("Chart hidden", px(4), getHeight() / 2f, axis);
            return;
        }
        long max = 1;
        for (int i = 0; i < n; i++) max = Math.max(max, Math.max(sa[i], sb[i]));
        String maxL = Money.compact(max);
        float left = axis.measureText(maxL) + px(8);
        float top = px(10);
        float bottom = getHeight() - px(22);
        float w = getWidth() - left;
        float h = bottom - top;
        canvas.drawLine(left, top, getWidth(), top, grid);
        canvas.drawLine(left, bottom, getWidth(), bottom, grid);
        canvas.drawText(maxL, 0, top + px(4), axis);
        canvas.drawText(Money.compact(0), 0, bottom + px(4), axis);

        float slot = w / n;
        float bar = Math.min(px(14), slot * 0.3f);
        float radius = px(3);
        for (int i = 0; i < n; i++) {
            float cx = left + slot * i + slot / 2;
            float ha = h * Math.max(0, sa[i]) / max;
            float hb = h * Math.max(0, sb[i]) / max;
            r.set(cx - bar - px(1), bottom - ha, cx - px(1), bottom);
            if (ha > 0) canvas.drawRoundRect(r, radius, radius, a);
            r.set(cx + px(1), bottom - hb, cx + bar + px(1), bottom);
            if (hb > 0) canvas.drawRoundRect(r, radius, radius, b);
            String s = labels[i];
            canvas.drawText(s, cx - axis.measureText(s) / 2, getHeight() - px(4), axis);
        }
    }
}
