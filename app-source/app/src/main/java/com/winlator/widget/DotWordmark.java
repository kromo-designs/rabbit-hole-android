package com.winlator.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

import java.util.HashMap;
import java.util.Map;

/** Dot-matrix wordmark with a blue square on the baseline - the same 5x7 dots as the Glyphy app's wordmark
 *  (kromo.designs branding), left-aligned and fitted to the view width. */
public class DotWordmark extends View {
    private static final Map<Character, String[]> FONT = new HashMap<>();
    static {
        FONT.put('S', new String[]{".####", "#....", "#....", ".###.", "....#", "....#", "####."});
        FONT.put('U', new String[]{"#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."});
        FONT.put('B', new String[]{"####.", "#...#", "#...#", "####.", "#...#", "#...#", "####."});
        FONT.put('A', new String[]{".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"});
        FONT.put('R', new String[]{"####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#"});
        FONT.put('H', new String[]{"#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"});
        FONT.put('I', new String[]{"#####", "..#..", "..#..", "..#..", "..#..", "..#..", "#####"});
        FONT.put('K', new String[]{"#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#"});
        FONT.put('D', new String[]{"####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####."});
        FONT.put('T', new String[]{"#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."});
        FONT.put('O', new String[]{".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."});
        FONT.put('L', new String[]{"#....", "#....", "#....", "#....", "#....", "#....", "#####"});
        FONT.put('E', new String[]{"#####", "#....", "#....", "####.", "#....", "#....", "#####"});
    }

    private String text, oldText = null;
    private final int cells;                          // letters the dot size is fitted to (kept fixed so swaps don't resize)
    private float t = 1;                              // swap progress: old dots scatter out, new ones in
    private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG), red = new Paint(Paint.ANTI_ALIAS_FLAG);

    public DotWordmark(Context context, String text) { this(context, text, text.length()); }

    public DotWordmark(Context context, String text, int cells) {
        super(context);
        this.text = text;
        this.cells = Math.max(cells, text.length());
        white.setColor(Color.WHITE);
        red.setColor(0xFF0A86D0);                     // the loading bar's blue
    }

    /** Swap the word with a dot-by-dot scatter (about 420 ms). */
    public void setText(String next) {
        if (next.equals(text)) return;
        oldText = text;
        text = next;
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0, 1).setDuration(420);
        anim.addUpdateListener((a) -> { t = (float)a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    private float pitch(int width) {
        int cols = cells * 6 - 1;
        return width / (cols + 3.9f);                 // room for the blue square after the word
    }

    /** Fixed pseudo-random 0..1 per dot, so each dot flips at its own moment during a swap. */
    private static float threshold(int n, int x, int y) {
        int h = n * 73856093 ^ x * 19349663 ^ y * 83492791;
        h ^= h >>> 13; h *= 0x5bd1e995; h ^= h >>> 15;
        return (h & 0xFFFF) / 65535f;
    }

    private void drawWord(Canvas canvas, String word, float pitch, float dot, boolean leaving) {
        for (int n = 0; n < word.length(); n++) {
            String[] rows = FONT.get(word.charAt(n));
            if (rows == null) continue;
            for (int y = 0; y < 7; y++) for (int x = 0; x < 5; x++) {
                if (rows[y].charAt(x) != '#') continue;
                float th = threshold(n, x, y) * 0.7f;  // each dot takes 30% of the swap to fade
                float k = Math.min(1, Math.max(0, (t - th) / 0.3f));
                float alpha = leaving ? 1 - k : k;
                if (alpha <= 0) continue;
                white.setAlpha(Math.round(255 * alpha));
                canvas.drawCircle((n * 6 + x) * pitch + pitch / 2, y * pitch + pitch / 2, dot / 2 * (0.4f + 0.6f * alpha), white);
            }
        }
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(w, Math.round(pitch(w) * 7) + 2);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float pitch = pitch(getWidth()), dot = pitch * 0.8f, redD = pitch * 1.9f, gap = pitch * 2f;
        float h = 7 * pitch;
        if (t < 1 && oldText != null) drawWord(canvas, oldText, pitch, dot, true);
        drawWord(canvas, text, pitch, dot, false);
        float len = t < 1 && oldText != null ? oldText.length() + (text.length() - oldText.length()) * t : text.length();
        float rx = (len * 6 - 1) * pitch + gap;
        canvas.drawRoundRect(rx, h - redD, rx + redD, h, redD * 0.2f, redD * 0.2f, red);
    }
}
