package com.winlator.widget;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.content.res.AssetFileDescriptor;
import android.graphics.BlurMaskFilter;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * Start-up screen shown over the game until its first real frame: a thick rounded bar on black that fills,
 * left to right, in the title logo's purple-to-blue gradient as loading progresses, over drifting motes.
 *
 * Progress is time-based against how long the previous start took (remembered in preferences), nudged
 * forward by real milestones (game window created), and only completes when {@link #finish()} is called.
 * It never reaches the end on its own: past the expected time it creeps towards ~97%.
 *
 * Tapping it is a tiny toy: the bar flares with a quick white glow and a short voice reaction from the
 * opening scenes plays (cut from the game's voice archives at PLAY; names in assets/subahibi/voices.txt).
 */
public class LoadingOverlay extends View {
    private static final String PREF_LAST_MS = "subahibi_last_load_ms";
    private static final long DEFAULT_MS = 60000, TIMEOUT_MS = 180000;

    private final SharedPreferences prefs;
    private final long start = SystemClock.uptimeMillis();
    private final long expected;
    private final Paint barBack = new Paint(Paint.ANTI_ALIAS_FLAG), barFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barGlow = new Paint(Paint.ANTI_ALIAS_FLAG), flashBar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flashHaze = new Paint(Paint.ANTI_ALIAS_FLAG);   // wide, soft outer part of the tap flare
    private static final int[] BAR_COLOURS = {0xFFA45CB4, 0xFF6A68C0, 0xFF0A86D0};   // from the title logo
    private float barW = -1;
    private final Paint flashFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path flashClip = new android.graphics.Path();
    private final Paint barOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Matrix gradShift = new android.graphics.Matrix();
    private LinearGradient barGrad;
    private static final float DRIFT_S = 4f;   // seconds for the colours to slide one full purple -> blue -> purple cycle
    private float floor = 0f;          // minimum progress from milestones
    private float shown = 0f;          // smoothed value on screen
    private long finishedAt = 0;
    private long glowAt = 0;
    private String[] voices;
    private final java.util.ArrayDeque<String> voiceBag = new java.util.ArrayDeque<>();
    private String lastVoice = null;
    private MediaPlayer player;
    private static final long GLOW_MS = 1100;

    // Soft drifting motes behind the bar (the title-screen glimmer idea, here where it can't disturb the game):
    // small, faint, slowly falling with a little sway and twinkle.
    private static final int MOTES = 46;
    private final float[] moteX = new float[MOTES], moteY = new float[MOTES], moteR = new float[MOTES];
    private final float[] moteV = new float[MOTES], motePhase = new float[MOTES], moteA = new float[MOTES];
    private final Paint motePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final java.util.Random rnd = new java.util.Random();
    private long lastFrame = 0;
    private static final float VOICE_VOLUME = 0.6f;   // ~40% softer: the clips are mastered louder than the game's own mix

    public LoadingOverlay(Context context, SharedPreferences prefs) {
        super(context);
        this.prefs = prefs;
        expected = Math.max(10000, Math.min(150000, prefs.getLong(PREF_LAST_MS, DEFAULT_MS)));

        barBack.setColor(0x1FFFFFFF);
        flashBar.setColor(Color.WHITE);
        flashBar.setStyle(Paint.Style.STROKE);
        flashHaze.setColor(Color.WHITE);
        flashHaze.setStyle(Paint.Style.STROKE);
        flashFill.setColor(Color.WHITE);
        barOutline.setStyle(Paint.Style.STROKE);
        barOutline.setColor(0xE6FFFFFF);

        voices = com.winlator.GamePatcher.voiceDir(context).list((d, n) -> n.endsWith(".ogg"));   // cut from the game
        if (voices == null) voices = new String[0];

        float dens = context.getResources().getDisplayMetrics().density;
        for (int i = 0; i < MOTES; i++) {
            moteX[i] = rnd.nextFloat();
            moteY[i] = rnd.nextFloat();
            moteR[i] = (0.7f + rnd.nextFloat() * 1.6f) * dens;
            moteV[i] = (0.012f + rnd.nextFloat() * 0.025f);        // screen heights per second
            motePhase[i] = rnd.nextFloat() * 6.283f;
            moteA[i] = 0.18f + rnd.nextFloat() * 0.4f;
        }
        motePaint.setMaskFilter(new BlurMaskFilter(1.2f * dens, BlurMaskFilter.Blur.NORMAL));

        setBackgroundColor(Color.BLACK);
        setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setClickable(true);   // the game underneath is still black; swallow taps until it shows
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && finishedAt == 0) {
            glowAt = SystemClock.uptimeMillis();
            playVoice();
            postInvalidateOnAnimation();
        }
        return true;
    }

    private void playVoice() {
        if (voices == null || voices.length == 0) return;
        if (voiceBag.isEmpty()) refillVoiceBag();
        String clip = voiceBag.poll();
        lastVoice = clip;
        releasePlayer();
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            mp.setDataSource(new java.io.File(com.winlator.GamePatcher.voiceDir(getContext()), clip).getPath());
            mp.setVolume(VOICE_VOLUME, VOICE_VOLUME);
            mp.setOnPreparedListener(MediaPlayer::start);
            mp.setOnCompletionListener((m) -> { if (player == m) releasePlayer(); });
            mp.prepareAsync();
            player = mp;
        }
        catch (Exception ignored) {}
    }

    private static String speaker(String clip) {
        int u = clip.indexOf('_');
        return u > 0 ? clip.substring(0, u) : clip;
    }

    /** Shuffle bag: every clip plays once before any repeats, in random order, and the next clip is (where
     *  possible) from a different character than the one just heard - also across the start of a new round. */
    private void refillVoiceBag() {
        java.util.ArrayList<String> left = new java.util.ArrayList<>(java.util.Arrays.asList(voices));
        java.util.Collections.shuffle(left);
        String prev = lastVoice;
        while (!left.isEmpty()) {
            int pick = -1;
            for (int i = 0; i < left.size(); i++) {
                String c = left.get(i);
                if (prev == null || (!speaker(c).equals(speaker(prev)) && !c.equals(prev))) { pick = i; break; }
            }
            if (pick < 0) for (int i = 0; i < left.size(); i++) if (!left.get(i).equals(prev)) { pick = i; break; }
            if (pick < 0) pick = 0;
            prev = left.remove(pick);
            voiceBag.add(prev);
        }
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        releasePlayer();
    }

    /** A real start-up step happened: progress shows at least this much from now on. */
    public void milestone(float atLeast) {
        floor = Math.max(floor, atLeast);
    }

    /** The game drew its first frame: fill the bar, fade out, remove, remember how long it took. */
    public void finish() {
        if (finishedAt != 0) return;
        finishedAt = SystemClock.uptimeMillis();
        prefs.edit().putLong(PREF_LAST_MS, finishedAt - start).apply();
        postInvalidateOnAnimation();
    }

    private float target(long now) {
        if (finishedAt != 0) return 1f;
        float t = (now - start) / (float)expected;
        float p = t < 1f ? 0.92f * (1f - (1f - t) * (1f - t))                        // ease out to 92% at the usual time
                          : 0.92f + 0.05f * (1f - (float)Math.exp(-(t - 1f) * 2f));   // then creep, never complete alone
        return Math.max(p, floor);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        if (finishedAt == 0 && now - start > TIMEOUT_MS) finish();   // never hide the game forever
        shown += (target(now) - shown) * (finishedAt != 0 ? 0.25f : 0.08f);

        int w = getWidth(), h = getHeight();
        float bw = Math.min(w * 0.46f, h * 1.1f), bh = Math.max(8f, h * 0.022f);   // thick bar, no logo
        float left = (w - bw) / 2f, top = (h - bh) / 2f;

        float dt = lastFrame == 0 ? 0 : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        float secs = (now - start) / 1000f;
        for (int i = 0; i < MOTES; i++) {
            moteY[i] += moteV[i] * dt;
            if (moteY[i] > 1.03f) { moteY[i] = -0.03f; moteX[i] = rnd.nextFloat(); }
            float sway = (float)Math.sin(secs * 0.5f + motePhase[i]) * 0.012f;
            float twinkle = 0.65f + 0.35f * (float)Math.sin(secs * 1.3f + motePhase[i] * 2f);
            motePaint.setColor(Color.argb((int)(255 * moteA[i] * twinkle), 255, 236, 240));   // faint warm white
            canvas.drawCircle((moteX[i] + sway) * w, moteY[i] * h, moteR[i], motePaint);
        }

        // the title logo's purple and blue, mirrored (purple -> blue -> purple) and slowly sliding along the bar
        float span = bw * 0.6f;                    // one purple -> blue sweep
        if (barW != bw) {
            barW = bw;
            barGrad = new LinearGradient(0, 0, span, 0, BAR_COLOURS, null, Shader.TileMode.MIRROR);
            barFill.setShader(barGrad);
            barGlow.setShader(barGrad);
            barGlow.setMaskFilter(new BlurMaskFilter(bh * 1.4f, BlurMaskFilter.Blur.NORMAL));
            barOutline.setStrokeWidth(Math.max(1.5f, bh * 0.12f));
            flashBar.setStrokeWidth(bh * 0.35f);                // tight: bright white right at the outline
            flashBar.setMaskFilter(new BlurMaskFilter(bh * 0.3f, BlurMaskFilter.Blur.NORMAL));
            flashHaze.setStrokeWidth(bh * 1.4f);                // wide: fades out slowly into the dark
            flashHaze.setMaskFilter(new BlurMaskFilter(bh * 2.6f, BlurMaskFilter.Blur.NORMAL));
        }
        gradShift.setTranslate(left + (secs % DRIFT_S) / DRIFT_S * span * 2f, 0);
        barGrad.setLocalMatrix(gradShift);
        float r = bh / 2f, fill = left + Math.max(bh, bw * shown);
        canvas.drawRoundRect(left, top, left + bw, top + bh, r, r, barBack);
        float o = barOutline.getStrokeWidth() * 1.5f;   // white outline just outside the track
        canvas.drawRoundRect(left - o, top - o, left + bw + o, top + bh + o, r + o, r + o, barOutline);
        float g = glowAt == 0 ? 0f : 1f - (now - glowAt) / (float)GLOW_MS;   // tap: a white flare inside and around the bar
        g = g > 0f ? g * g * (3f - 2f * g) : 0f;       // smooth rise and a long, gentle fade
        barGlow.setAlpha((int)(110 + 145 * g));
        canvas.drawRoundRect(left, top, fill, top + bh, r, r, barGlow);
        canvas.drawRoundRect(left, top, fill, top + bh, r, r, barFill);
        if (g > 0f) {                                   // white glow on the bar itself
            flashFill.setAlpha((int)(120 * g));
            canvas.drawRoundRect(left, top, fill, top + bh, r, r, flashFill);
        }
        if (g > 0f) {                                   // white flare around the outside of the outline
            flashBar.setAlpha((int)(255 * g));
            flashHaze.setAlpha((int)(150 * g));
            float fo = o + flashBar.getStrokeWidth() / 2f, ho = o + flashHaze.getStrokeWidth() / 2f;
            flashClip.reset();                          // keep the bar itself clear: only the outside lights up
            flashClip.addRoundRect(left - o, top - o, left + bw + o, top + bh + o, r + o, r + o, android.graphics.Path.Direction.CW);
            int save = canvas.save();
            canvas.clipOutPath(flashClip);
            canvas.drawRoundRect(left - ho, top - ho, left + bw + ho, top + bh + ho, r + ho, r + ho, flashHaze);
            canvas.drawRoundRect(left - fo, top - fo, left + bw + fo, top + bh + fo, r + fo, r + fo, flashBar);
            canvas.restoreToCount(save);
        }

        if (finishedAt != 0 && shown > 0.995f) {
            if (getAlpha() == 1f) {
                animate().alpha(0f).setStartDelay(150).setDuration(450).withEndAction(() -> {
                    if (getParent() instanceof ViewGroup) ((ViewGroup)getParent()).removeView(this);
                }).start();
            }
            return;
        }
        postInvalidateOnAnimation();
    }
}
