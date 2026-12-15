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

/** Ring chart with thin gaps between segments and two lines of text in the middle. */
public class DonutChartView extends View {
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint top = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bottom = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private long[] values = new long[0];
    private int[] colors = new int[0];
    private String centerTop;
    private String centerBottom;
    private final float stroke;

    public DonutChartView(Context c) {
        this(c, null);
    }

    public DonutChartView(Context c, AttributeSet a) {
        super(c, a);
        stroke = px(13);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(stroke);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(stroke);
        track.setColor(ContextCompat.getColor(c, R.color.chip_bg));
        top.setTextAlign(Paint.Align.CENTER);
        top.setTextSize(sp(15));
        top.setColor(ContextCompat.getColor(c, R.color.text_primary));
        top.setFakeBoldText(true);
        bottom.setTextAlign(Paint.Align.CENTER);
        bottom.setTextSize(sp(12));
        bottom.setColor(ContextCompat.getColor(c, R.color.text_secondary));
    }

    private float px(float dp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics());
    }

    private float sp(float s) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, s, getResources().getDisplayMetrics());
    }

    public void setData(long[] values, int[] colors, String centerTop, String centerBottom) {
        this.values = values;
        this.colors = colors;
        this.centerTop = centerTop;
        this.centerBottom = centerBottom;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int size = (int) px(140);
        int width = resolveSize(size, w);
        setMeasuredDimension(width, Math.min(width, resolveSize(size, h)));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float r = size / 2f - stroke / 2f - px(2);
        rect.set(cx - r, cy - r, cx + r, cy + r);
        long total = 0;
        for (long v : values) total += Math.max(0, v);
        canvas.drawArc(rect, 0, 360, false, track);
        // Privacy mode: segment sizes would reveal the hidden amounts.
        boolean masked = com.kshitij.accounttracker.domain.Money.masked();
        if (masked) {
            fit(top, "Hidden", r * 1.6f, sp(15));
            canvas.drawText("Hidden", cx, cy + top.getTextSize() / 3f, top);
            return;
        }
        if (total > 0) {
            float start = -90f;
            int nonZero = 0;
            for (long v : values) if (v > 0) nonZero++;
            float gap = nonZero > 1 ? 3f : 0f;
            for (int i = 0; i < values.length; i++) {
                if (values[i] <= 0) continue;
                float sweep = 360f * values[i] / total;
                arc.setColor(colors[i % colors.length]);
                float s = Math.max(0.5f, sweep - gap);
                canvas.drawArc(rect, start + gap / 2f, s, false, arc);
                start += sweep;
            }
        }
        float textMax = r * 1.6f;
        if (centerTop != null) {
            fit(top, centerTop, textMax, sp(15));
            canvas.drawText(centerTop, cx, cy + (centerBottom == null ? top.getTextSize() / 3f : -px(1)), top);
        }
        if (centerBottom != null) {
            fit(bottom, centerBottom, textMax, sp(12));
            canvas.drawText(centerBottom, cx, cy + bottom.getTextSize() + px(2), bottom);
        }
    }

    private static void fit(Paint p, String s, float max, float base) {
        p.setTextSize(base);
        while (p.measureText(s) > max && p.getTextSize() > 8) p.setTextSize(p.getTextSize() - 1);
    }
}
