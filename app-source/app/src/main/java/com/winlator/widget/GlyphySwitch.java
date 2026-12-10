package com.winlator.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** The Glyphy app's switch: a 40x24 rounded-square track (grey, purple-tinged blue when on) with an 18x18 square thumb that
 *  slides 16 px and turns from light grey to white (180 ms). Matches .switch in Glyphy's mobile.css. */
public class GlyphySwitch extends View {
    public interface OnChange { void changed(boolean on); }

    private static final long MS = 180;
    private final float d = getResources().getDisplayMetrics().density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean on;
    private float pos;             // 0 = off, 1 = on (animated)
    private long animStart = 0;
    private float animFrom;
    private OnChange listener;

    public GlyphySwitch(Context context, boolean checked) {
        super(context);
        on = checked;
        pos = checked ? 1 : 0;
        setClickable(true);
        setOnClickListener((v) -> toggle());
    }

    public void setOnChange(OnChange l) { listener = l; }

    public void toggle() {
        on = !on;
        animFrom = pos;
        animStart = SystemClock.uptimeMillis();
        if (listener != null) listener.changed(on);
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(Math.round(40 * d), Math.round(24 * d));
    }

    private static int mix(int a, int b, float t) {
        int r = 0;
        for (int s = 0; s < 32; s += 8) {
            int ca = (a >>> s) & 255, cb = (b >>> s) & 255;
            r |= Math.round(ca + (cb - ca) * t) << s;
        }
        return r;
    }

    @Override
    protected void onDraw(Canvas c) {
        float target = on ? 1 : 0;
        if (animStart != 0) {
            float t = Math.min(1f, (SystemClock.uptimeMillis() - animStart) / (float)MS);
            float e = 1 - (1 - t) * (1 - t) * (1 - t);      // close to cubic-bezier(0.2, 0.8, 0.2, 1)
            pos = animFrom + (target - animFrom) * e;
            if (t >= 1) animStart = 0; else postInvalidateOnAnimation();
        }
        paint.setColor(mix(0x29FFFFFF, 0xFF307BC9, pos)   /* loading-bar blue, 25% toward its purple */);
        r.set(0, 0, 40 * d, 24 * d);
        c.drawRoundRect(r, 7 * d, 7 * d, paint);
        paint.setColor(mix(0xFFBDBDBD, 0xFFFFFFFF, pos));
        float x = (3 + 16 * pos) * d;
        r.set(x, 3 * d, x + 18 * d, 21 * d);
        c.drawRoundRect(r, 4.5f * d, 4.5f * d, paint);
    }
}
