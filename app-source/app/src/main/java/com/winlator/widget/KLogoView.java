package com.winlator.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * The kromo.designs logo with the Glyphy app's hidden feature: tap to pour in the next colour
 * (white -> purple/blue gradient -> gone -> white). The gradient is the loading bar's, held still: purple on the
 * left to blue on the right. The new colour rises from the bottom with a wavy surface (460 ms, ease-out
 * cubic); draining to "gone" leaves a thin dark-grey outline that fades out (300 ms). Ported from Glyphy's ui.js.
 */
public class KLogoView extends View {
    private static final int GRADIENT = 0x00FFFFFE;                 // marker: the moving purple/blue fill
    private static final int[] COLORS = {Color.WHITE, GRADIENT, Color.TRANSPARENT};
    private static final int[] BAR_COLOURS = {0xFFAD6CBB, 0xFF7977C6, 0xFF2292D5};   // LoadingOverlay's colours with a 10% white veil
    private android.graphics.LinearGradient grad;
    private final android.graphics.Matrix gradShift = new android.graphics.Matrix();
    private static final long POUR_MS = 460, OUTLINE_MS = 300;

    private final Bitmap logo;
    private Bitmap mask, outline;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), maskPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint plain = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF dst = new RectF();
    private int index = 0, from = Color.WHITE;
    private long pourStart = 0, outlineStart = 0;
    private boolean outlineOn = false;

    public KLogoView(Context context, int logoRes) {
        super(context);
        logo = BitmapFactory.decodeResource(context.getResources(), logoRes);
        maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        setClickable(true);
        setContentDescription("kromo.designs logo");
        setOnClickListener((v) -> pour());
    }

    private void pour() {
        if (pourStart != 0) return;
        from = COLORS[index];
        index = (index + 1) % COLORS.length;
        outlineOn = COLORS[index] == Color.TRANSPARENT;
        outlineStart = 0;
        pourStart = SystemClock.uptimeMillis();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        float s = Math.min(w / (float)logo.getWidth(), h / (float)logo.getHeight());
        float lw = logo.getWidth() * s, lh = logo.getHeight() * s;
        dst.set((w - lw) / 2, (h - lh) / 2, (w + lw) / 2, (h + lh) / 2);
        mask = Bitmap.createScaledBitmap(logo, Math.max(1, Math.round(lw)), Math.max(1, Math.round(lh)), true);
        // spread past both edges so the logo shows a soft middle stretch of purple -> blue, not the full-strength ends
        grad = new android.graphics.LinearGradient(-lw * 0.45f, -lh * 0.16f, lw * 1.45f, lh * 0.51f, BAR_COLOURS, null, android.graphics.Shader.TileMode.CLAMP);
        outline = makeOutline(mask, Math.max(1, Math.round(getResources().getDisplayMetrics().density * 0.9f)));
    }

    /** Edge of the logo: solid alpha minus the alpha eroded by r pixels, painted rgb(56,56,56). */
    private static Bitmap makeOutline(Bitmap m, int r) {
        int w = m.getWidth(), h = m.getHeight();
        int[] px = new int[w * h];
        m.getPixels(px, 0, w, 0, 0, w, h);
        boolean[] solid = new boolean[w * h];
        for (int i = 0; i < px.length; i++) solid[i] = (px[i] >>> 24) > 127;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if (!solid[y * w + x]) continue;
            boolean edge = false;
            for (int dy = -r; dy <= r && !edge; dy++) for (int dx = -r; dx <= r; dx++) {
                int xx = x + dx, yy = y + dy;
                if (xx < 0 || yy < 0 || xx >= w || yy >= h || !solid[yy * w + xx]) { edge = true; break; }
            }
            if (edge) out[y * w + x] = 0xFF383838;
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888);
    }

    /** Liquid surface in a 100x100 box: from x-100 to 300 at height y with amplitude a. */
    private static Path wave(float x, float y, float a) {
        Path p = new Path();
        p.moveTo(x - 100, y);
        float cx = x - 100;
        for (int k = 0; k < 8; k++) {
            p.quadTo(cx + 12.5f, y - a, cx + 25, y);
            p.quadTo(cx + 37.5f, y + a, cx + 50, y);
            cx += 50;
        }
        return p;
    }

    private void drawFilled(Canvas c, int color, Path clip) {
        if (color == Color.TRANSPARENT) return;
        if (color == GRADIENT && grad != null) {
            gradShift.setTranslate(dst.left, dst.top);                // still: purple at top-left to blue
            grad.setLocalMatrix(gradShift);
            fill.setColor(Color.WHITE);
            fill.setShader(grad);
        }
        else {
            fill.setShader(null);
            fill.setColor(color);
        }
        if (clip == null) c.drawRect(dst, fill);
        else c.drawPath(clip, fill);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (mask == null) return;
        long now = SystemClock.uptimeMillis();
        int to = COLORS[index];
        // the "gone" outline sits underneath while the colour drains, then fades
        if (outlineOn) {
            float alpha = 1f;
            if (outlineStart != 0) alpha = 1f - Math.min(1f, (now - outlineStart) / (float)OUTLINE_MS);
            if (alpha <= 0) outlineOn = false;
            else {
                plain.setAlpha(Math.round(alpha * 255));
                canvas.drawBitmap(outline, dst.left, dst.top, plain);
                if (outlineStart != 0) postInvalidateOnAnimation();
            }
        }
        int save = canvas.saveLayer(dst, null);
        if (pourStart != 0) {
            float t = Math.min(1f, (now - pourStart) / (float)POUR_MS), e = 1 - (1 - t) * (1 - t) * (1 - t);
            float y = 110 - 124 * e, x = -50 * e, a = 7 * (1 - e) + 0.5f;
            Path surf = wave(x, y, a);
            Path old = new Path(surf); old.lineTo(x + 300, -200); old.lineTo(x - 100, -200); old.close();
            Path neu = new Path(surf); neu.lineTo(x + 300, 300); neu.lineTo(x - 100, 300); neu.close();
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(dst.width() / 100f, dst.height() / 100f);
            m.postTranslate(dst.left, dst.top);
            old.transform(m); neu.transform(m);
            drawFilled(canvas, from, old);
            drawFilled(canvas, to, neu);
            if (t >= 1) {
                pourStart = 0;
                if (outlineOn) outlineStart = now;
            }
            postInvalidateOnAnimation();
        } else {
            drawFilled(canvas, to, null);
        }
        canvas.drawBitmap(mask, dst.left, dst.top, maskPaint);
        canvas.restoreToCount(save);
    }
}
