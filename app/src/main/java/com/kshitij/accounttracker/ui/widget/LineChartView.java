package com.kshitij.accounttracker.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.domain.Money;

/** Balance-over-time line with a soft gradient fill, like Trackwallet's "Total Balance" chart. */
public class LineChartView extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
    private long[] values = new long[0];
    private String[] labels = new String[0];
    private int markerIndex = -1;
    private final int color;

    public LineChartView(Context c) {
        this(c, null);
    }

    public LineChartView(Context c, AttributeSet a) {
        super(c, a);
        color = ContextCompat.getColor(c, R.color.primary);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(px(2.2f));
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(color);
        fill.setStyle(Paint.Style.FILL);
        axis.setTextSize(px(11));
        axis.setColor(ContextCompat.getColor(c, R.color.text_secondary));
        grid.setColor(ContextCompat.getColor(c, R.color.divider));
        grid.setStrokeWidth(px(1));
        marker.setColor(color);
    }

    private float px(float dp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics());
    }

    /** @param labels x-axis labels, same length as values (a few are drawn); may be null */
    public void setData(long[] values, String[] labels, int markerIndex) {
        this.values = values;
        this.labels = labels == null ? new String[0] : labels;
        this.markerIndex = markerIndex;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize((int) px(300), w), resolveSize((int) px(170), h));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (values.length == 0) return;
        if (Money.masked()) {
            // Privacy mode: the line's shape would reveal the hidden amounts.
            canvas.drawText("Chart hidden", px(4), getHeight() / 2f, axis);
            return;
        }
        long min = Long.MAX_VALUE, max = Long.MIN_VALUE;
        for (long v : values) {
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        if (min == max) {
            long pad = Math.max(100_00, Math.abs(max) / 10);
            min -= pad;
            max += pad;
        }
        String maxL = Money.compact(max), minL = Money.compact(min);
        float left = Math.max(axis.measureText(maxL), axis.measureText(minL)) + px(8);
        float right = getWidth() - px(4);
        float top = px(10);
        float bottom = getHeight() - px(22);
        float h = bottom - top;
        float w = right - left;

        canvas.drawLine(left, top, right, top, grid);
        canvas.drawLine(left, bottom, right, bottom, grid);
        canvas.drawText(maxL, 0, top + px(4), axis);
        canvas.drawText(minL, 0, bottom + px(4), axis);

        Path p = new Path();
        Path area = new Path();
        int n = values.length;
        for (int i = 0; i < n; i++) {
            float x = n == 1 ? left + w / 2 : left + w * i / (n - 1);
            float y = bottom - h * (values[i] - min) / (float) (max - min);
            if (i == 0) {
                p.moveTo(x, y);
                area.moveTo(x, bottom);
                area.lineTo(x, y);
            } else {
                p.lineTo(x, y);
                area.lineTo(x, y);
            }
            if (i == n - 1) area.lineTo(x, bottom);
        }
        area.close();
        fill.setShader(new LinearGradient(0, top, 0, bottom,
                (color & 0x00FFFFFF) | 0x55000000, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        canvas.drawPath(area, fill);
        canvas.drawPath(p, line);

        if (markerIndex >= 0 && markerIndex < n) {
            float x = n == 1 ? left + w / 2 : left + w * markerIndex / (n - 1);
            float y = bottom - h * (values[markerIndex] - min) / (float) (max - min);
            canvas.drawCircle(x, y, px(4), marker);
        }

        if (labels.length == n && n > 1) {
            int[] idx = n >= 5 ? new int[]{0, n / 4, n / 2, (3 * n) / 4, n - 1} : new int[]{0, n - 1};
            for (int k = 0; k < idx.length; k++) {
                int i = idx[k];
                String s = labels[i];
                float x = left + w * i / (n - 1);
                float tw = axis.measureText(s);
                float tx = Math.max(left - tw / 2, Math.min(right - tw, x - tw / 2));
                canvas.drawText(s, tx, getHeight() - px(4), axis);
            }
        }
    }
}
