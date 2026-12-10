package com.winlator.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.widget.ImageView;

/**
 * Launcher banner. Tap it to pour in the next look, with the same liquid wave as the kromo.designs logo:
 * black and white (default) -> purple-to-blue (the loading bar's gradient) -> original colours -> black and white.
 */
public class BannerView extends ImageView {
    private static final long POUR_MS = 620;
    private Bitmap bitmap;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final ColorFilter[] looks;
    private int index = 0, from = 0;   // opens in the purple -> blue look
    private long pourStart = 0;

    /** Swap in another picture of the same shape (the CG read from the player's game replaces the bundled art). */
    public void setBanner(Bitmap next) {
        bitmap = next;
        tinted = gradientTone(next);
        setImageBitmap(next);
        invalidate();
    }

    public BannerView(Context context, int res) {
        super(context);
        bitmap = BitmapFactory.decodeResource(context.getResources(), res);
        tinted = gradientTone(bitmap);
        setImageBitmap(bitmap);                                   // for sizing (adjustViewBounds)
        ColorMatrix grey = new ColorMatrix();
        grey.setSaturation(0f);
        looks = new ColorFilter[]{
            null,                                                 // look 0 is the purple -> blue picture (tinted)
            null,
            new ColorMatrixColorFilter(grey),
        };
        setClickable(true);
        setOnClickListener((v) -> {
            if (pourStart != 0) return;
            from = index;
            index = (index + 1) % looks.length;
            pourStart = SystemClock.uptimeMillis();
            invalidate();
        });
    }

    private Bitmap tinted;

    /** The loading bar's look: brightness mapped black -> tint -> white, the tint running purple (left) -> blue (right). */
    static Bitmap gradientTone(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        for (int x = 0; x < w; x++) {
            float f = x / (float)Math.max(1, w - 1);
            float tr = 0xA4 + (0x0A - 0xA4) * f, tg = 0x5C + (0x86 - 0x5C) * f, tb = 0xB4 + (0xD0 - 0xB4) * f;
            for (int y = 0; y < h; y++) {
                int c = px[y * w + x];
                float l = (0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255)) / 255f;
                float r, g, b;
                if (l < 0.5f) { float k = l * 2; r = tr * k; g = tg * k; b = tb * k; }
                else { float k = (l - 0.5f) * 2; r = tr + (255 - tr) * k; g = tg + (255 - tg) * k; b = tb + (255 - tb) * k; }
                r += (255 - r) * 0.10f; g += (255 - g) * 0.10f; b += (255 - b) * 0.10f;   // 10% white wash
                px[y * w + x] = 0xFF000000 | (int)r << 16 | (int)g << 8 | (int)b;
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /** Duotone colour filter: the image's brightness mapped from dark to light. */
    public static float[] duotone(int dark, int light) {
        float[] m = new float[20];
        float[] lum = {0.299f, 0.587f, 0.114f};
        for (int c = 0; c < 3; c++) {
            int sh = 16 - 8 * c;
            float d = (dark >> sh) & 255, l = (light >> sh) & 255;
            for (int k = 0; k < 3; k++) m[c * 5 + k] = lum[k] * (l - d) / 255f;
            m[c * 5 + 4] = d;
        }
        m[18] = 1;
        return m;
    }

    private void drawLook(Canvas c, int look) {
        paint.setColorFilter(looks[look]);
        c.save();
        c.concat(getImageMatrix());
        c.drawBitmap(look == 0 && tinted != null ? tinted : bitmap, 0, 0, paint);
        c.restore();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (pourStart == 0) {
            drawLook(canvas, index);
            return;
        }
        float t = Math.min(1f, (SystemClock.uptimeMillis() - pourStart) / (float)POUR_MS);
        float e = 1 - (1 - t) * (1 - t) * (1 - t);
        float y = 110 - 124 * e, x = -50 * e, a = 7 * (1 - e) + 0.5f;
        Path p = new Path();                                      // the new look rises from the bottom, wavy surface
        p.moveTo(x - 100, y);
        float cx = x - 100;
        for (int k = 0; k < 8; k++) {
            p.quadTo(cx + 12.5f, y - a, cx + 25, y);
            p.quadTo(cx + 37.5f, y + a, cx + 50, y);
            cx += 50;
        }
        p.lineTo(x + 300, 300);
        p.lineTo(x - 100, 300);
        p.close();
        Matrix m = new Matrix();
        m.setScale(getWidth() / 100f, getHeight() / 100f);
        p.transform(m);

        drawLook(canvas, from);
        canvas.save();
        canvas.clipPath(p);
        drawLook(canvas, index);
        canvas.restore();
        if (t >= 1) pourStart = 0;
        postInvalidateOnAnimation();
    }
}
