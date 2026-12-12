package com.winlator;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.core.FileUtils;
import com.winlator.core.PreloaderDialog;
import com.winlator.core.UnitUtils;
import com.winlator.xenvironment.RootFS;
import com.winlator.xenvironment.RootFSInstaller;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.Executors;

/**
 * Entry screen of the Subarashiki Hibi HD build. Finds the game folder on shared storage,
 * checks for the English patch, prepares a dedicated Wine container (Japanese locale,
 * MS Gothic/Mincho metric-compatible IPA fonts) and boots BGI.exe straight into the game.
 */
public class GameLauncherActivity extends AppCompatActivity {
    public static final String EXTRA_GAME_MODE = "subahibi_game_mode";
    private static final int REQUEST_STORAGE = 11;
    private static final int REQUEST_PICK_FOLDER = 12;
    private static final int[] LOADING_DOTS = {0xA45CB4, 0x6A68C0, 0x0A86D0};   // loading bar purple -> blue
    private static final String PREF_GAME_DIR = "subahibi_game_dir";
    private static final String PREF_CONTAINER_ID = "subahibi_container_id";
    // Bump when the one-time container setup below changes, so existing installs re-run it.
    private static final String PREF_SKIP_INTROS = "subahibi_skip_intros";
    private static final String PREF_UNLOCK_ALL = "subahibi_unlock_all";
    private static final String PREF_SHORT_CREDITS = "subahibi_short_credits";
    private static final String SETUP_VERSION = "15";
    private TextView versionView;
    // Where the README explains which game edition and English patch to get.
    private static final String GET_THE_GAME_URL = "https://github.com/kromo-designs/rabbit-hole-android#get-the-game";
    private static final String WINEDEBUG = "-all";
    private static final String PREF_PATCH_STATUS = "subahibi_patch_status";
    private static final String GAME_SCREEN_SIZE = "1920x1080";
    private static final String GAME_WINCOMPONENTS = "direct3d=1,directsound=1,directmusic=1,directshow=1,directplay=0,xaudio=1,vcrun2005=0,vcrun2010=1,wmdecoder=1";
    private static final String[] FONT_FILES = {"SubahibiGothic.otf", "ipam.ttf", "ipamp.ttf"};
    // Face names BGI and the English patch ask for -> replacement family.
    // SubahibiGothic (android-port/tools/make_reading_font.py): Japanese from Noto Sans Mono CJK JP Bold,
    // English from Roboto Mono SemiBold, on MS Gothic's grid and vertical metrics, sized for phone screens.
    private static final String[][] FONT_REPLACEMENTS = {
        {"MS Gothic", "SubahibiGothic"},
        {"ＭＳ ゴシック", "SubahibiGothic"},
        {"MS PGothic", "SubahibiGothic"},
        {"ＭＳ Ｐゴシック", "SubahibiGothic"},
        {"MS UI Gothic", "SubahibiGothic"},
        {"MS Mincho", "IPAMincho"},
        {"ＭＳ 明朝", "IPAMincho"},
        {"MS PMincho", "IPAPMincho"},
        {"ＭＳ Ｐ明朝", "IPAPMincho"},
    };

    private SharedPreferences preferences;
    private TextView statusView;
    private TextView patchView;
    private Button playButton;
    private PreloaderDialog preloaderDialog;
    private File gameDir;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = PreferenceManager.getDefaultSharedPreferences(this);
        // Play time started being counted in this version; before that, start from Android's usage stats for the app
        // (Digital Wellbeing: 19 h 08 m in the foreground from install to 29/11/2026, launcher included).
        preloaderDialog = new PreloaderDialog(this);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        buildUI();
        if (!hasStoragePermission()) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_STORAGE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (loading && !isFinishing()) hideLoading();   // back from the game: PLAY again
        updateVersionText();
        refreshStatus();
    }

    // ---------------------------------------------------------------- UI

    private int dp(float value) {
        return (int)UnitUtils.dpToPx(value);
    }

    private Button makeButton(String text, boolean primary) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(0xFFF2F2F2);
        button.setStateListAnimator(null);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, primary ? 20 : 15);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(primary ? 0xFF2F7DD1 : 0xFF292929);   // Glyphy --btn
        button.setBackground(bg);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(primary ? 56 : 48));
        params.topMargin = dp(10);
        button.setLayoutParams(params);
        if (!primary) {   // Glyphy sidebar/drawer rows: text on the left
            button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            button.setPadding(dp(18), 0, dp(18), 0);
        }
        return button;
    }

    // "LOADING" inside the PLAY button while the game starts, with three dots (purple -> blue, like the loading bar) that light up one after another
    private final android.os.Handler loadingHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private int loadingPhase = 0;
    private boolean loading = false;
    private final Runnable loadingTick = new Runnable() {
        @Override
        public void run() {
            if (!loading) return;
            String dots = "\u25cf\u25cf\u25cf";
            android.text.SpannableStringBuilder t = new android.text.SpannableStringBuilder("LOADING  ");
            int start = t.length();
            t.append(dots);
            for (int i = 0; i < 3; i++) {
                int alpha = i == loadingPhase % 3 ? 0xFF : (i == (loadingPhase + 2) % 3 ? 0x80 : 0x40);
                t.setSpan(new android.text.style.ForegroundColorSpan((alpha << 24) | LOADING_DOTS[i]), start + i, start + i + 1, 0);
            }
            t.setSpan(new android.text.style.RelativeSizeSpan(0.6f), start, start + 3, 0);
            playButton.setText(t);
            loadingPhase++;
            loadingHandler.postDelayed(this, 260);
        }
    };

    /** Glyphy-style row: label at the left, GlyphySwitch at the right edge; tapping the row toggles. */
    private FrameLayout makeSwitchRow(String label, String pref, boolean def) {
        FrameLayout row = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(0xFF292929);
        row.setBackground(bg);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        rowParams.topMargin = dp(10);
        row.setLayoutParams(rowParams);
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(0xFFF2F2F2);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setSingleLine(true);
        text.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        text.setPadding(dp(18), 0, dp(70), 0);   // left like the other rows; room for the switch
        row.addView(text, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        com.winlator.widget.GlyphySwitch sw = new com.winlator.widget.GlyphySwitch(this, preferences.getBoolean(pref, def));
        sw.setOnChange((on) -> preferences.edit().putBoolean(pref, on).apply());
        FrameLayout.LayoutParams swParams = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
        swParams.rightMargin = dp(16);
        row.addView(sw, swParams);
        row.setOnClickListener((v) -> sw.toggle());
        return row;
    }

    private static void fadeText(TextView view, String text) {
        view.animate().cancel();
        view.animate().alpha(0).setDuration(160).withEndAction(() -> {
            view.setText(text);
            view.animate().alpha(1).setDuration(220).start();
        }).start();
    }

    private void showLoading() {
        if (loading) return;
        loading = true;
        playButton.setClickable(false);
        loadingPhase = 0;
        loadingTick.run();
    }

    private void hideLoading() {
        loading = false;
        loadingHandler.removeCallbacks(loadingTick);
        if (playButton != null) {
            playButton.setText("PLAY");
            playButton.setClickable(true);
        }
    }

    /** Footer: total time played, version, build date. */
    private void updateVersionText() {
        if (versionView == null) return;
        long min = preferences.getLong(XServerDisplayActivity.PREF_PLAY_MS, 0) / 60000;
        versionView.setText("PLAYED " + (min / 60) + "h " + String.format(java.util.Locale.ROOT, "%02d", min % 60) + "m\n" +
            "v" + BuildConfig.VERSION_NAME + "\nUpdated " + BuildConfig.BUILD_DATE);
    }

    private void buildUI() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(0xFF000000);
        scrollView.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);   // menu block sits in the middle of the screen (scrolls if it doesn't fit)
        root.setPadding(dp(28), dp(20), dp(28), dp(84));   // room for the corner badge
        scrollView.addView(root);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setLayoutParams(new LinearLayout.LayoutParams(Math.min(dp(520), getResources().getDisplayMetrics().widthPixels - dp(56)), LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(column);

        // Banner artwork, full column width, rounded corners
        // tap: pour in the next look (purple-to-blue -> original -> black & white), like the kromo.designs logo
        banner = new com.winlator.widget.BannerView(this, R.drawable.launcher_banner);
        banner.setAdjustViewBounds(true);
        banner.setScaleType(ImageView.ScaleType.FIT_CENTER);
        banner.setClipToOutline(true);
        GradientDrawable bannerShape = new GradientDrawable();
        bannerShape.setCornerRadius(dp(14));
        banner.setBackground(bannerShape);
        LinearLayout.LayoutParams bannerParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bannerParams.bottomMargin = dp(14);
        banner.setLayoutParams(bannerParams);
        column.addView(banner);

        // Glyphy-style brand block: dot-matrix wordmark with its blue square, Japanese title, mono byline
        com.winlator.widget.DotWordmark title = new com.winlator.widget.DotWordmark(this, "RABBITHOLE", "SUBARASHIKI HIBI".length());
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dp(4);
        titleParams.bottomMargin = dp(8);
        title.setLayoutParams(titleParams);
        column.addView(title);

        TextView jpTitle = new TextView(this);
        jpTitle.setText("\u30e9\u30d3\u30c3\u30c8\u30db\u30fc\u30eb");   // ラビットホール
        jpTitle.setTextColor(0xFFF2F2F2);
        jpTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        column.addView(jpTitle);

        TextView subtitle = new TextView(this);
        subtitle.setText("HD \u00b7 ANDROID EDITION");
        subtitle.setTextColor(0xFF808080);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        subtitle.setTypeface(Typeface.MONOSPACE);
        subtitle.setLetterSpacing(0.04f);
        subtitle.setPadding(0, dp(2), 0, 0);
        column.addView(subtitle);

        // hidden: tapping the name swaps to the original title (Subarashiki Hibi / 素晴らしき日々) and back
        final boolean[] original = {false};
        View.OnClickListener swapName = (v) -> {
            original[0] = !original[0];
            title.setText(original[0] ? "SUBARASHIKI HIBI" : "RABBITHOLE");
            fadeText(jpTitle, original[0] ? "\u7d20\u6674\u3089\u3057\u304d\u65e5\u3005" : "\u30e9\u30d3\u30c3\u30c8\u30db\u30fc\u30eb");
            fadeText(subtitle, original[0] ? "WONDERFUL EVERYDAY \u00b7 HD \u00b7 ANDROID EDITION" : "HD \u00b7 ANDROID EDITION");
        };
        title.setOnClickListener(swapName);
        jpTitle.setOnClickListener(swapName);
        subtitle.setOnClickListener(swapName);

        statusView = new TextView(this);
        statusView.setTextColor(0x99EBEBF5);                 // Glyphy --secondary
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        statusView.setTypeface(Typeface.MONOSPACE);
        statusView.setLineSpacing(0, 1.25f);
        statusView.setPadding(0, dp(12), 0, 0);
        column.addView(statusView);

        patchView = new TextView(this);
        patchView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        patchView.setTypeface(Typeface.MONOSPACE);
        patchView.setLineSpacing(0, 1.25f);
        patchView.setPadding(0, dp(4), 0, dp(4));
        column.addView(patchView);

        playButton = makeButton("PLAY", true);
        playButton.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        playButton.setLetterSpacing(0.08f);
        playButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        playButton.setTextColor(Color.BLACK);
        ((GradientDrawable)playButton.getBackground()).setColor(0xFFD9DCE1);   // soft grey, easier on the eyes
        playButton.setOnClickListener((v) -> startGame());
        column.addView(playButton);


        // Skip the opening logo (QTO) and content-warning card before the title menu: on by default.
        column.addView(makeSwitchRow("Skip opening & content warning", PREF_SKIP_INTROS, true));
        // Gallery CGs and scene replays all open; off shows only what this save has unlocked (applied at PLAY).
        column.addView(makeSwitchRow("Unlock all CGs & scenes", PREF_UNLOCK_ALL, false));
        // Staff rolls pass in ~8 s instead of ~5 slow minutes; off restores the full-length credits (applied at PLAY).
        column.addView(makeSwitchRow("Short ending credits", PREF_SHORT_CREDITS, true));

        Button helpButton = makeButton("Touch controls", false);
        helpButton.setOnClickListener((v) -> showControlsHelp());
        column.addView(helpButton);


        // Advanced settings, with "choose game folder" as a small icon button to its right
        LinearLayout advancedRow = new LinearLayout(this);
        advancedRow.setOrientation(LinearLayout.HORIZONTAL);
        Button advancedButton = makeButton("Advanced (Winlator settings)", false);
        advancedButton.setOnClickListener((v) -> startActivity(new Intent(this, MainActivity.class)));
        LinearLayout.LayoutParams advParams = new LinearLayout.LayoutParams(0, dp(48), 1f);
        advParams.topMargin = dp(10);
        advancedButton.setLayoutParams(advParams);
        advancedButton.setStateListAnimator(null);

        advancedRow.addView(advancedButton);

        android.widget.ImageButton folderButton = new android.widget.ImageButton(this);
        folderButton.setImageResource(R.drawable.icon_popup_menu_folder_open);
        folderButton.setColorFilter(Color.WHITE);
        folderButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        folderButton.setPadding(dp(13), dp(13), dp(13), dp(13));
        folderButton.setContentDescription("Choose game folder");
        folderButton.setTooltipText("Choose game folder");
        GradientDrawable folderBg = new GradientDrawable();
        folderBg.setCornerRadius(dp(12));
        folderBg.setColor(0xFF292929);
        folderButton.setBackground(folderBg);
        folderButton.setOnClickListener((v) -> pickFolder());
        LinearLayout.LayoutParams folderParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        folderParams.leftMargin = dp(10);
        folderParams.topMargin = dp(10);
        folderButton.setLayoutParams(folderParams);
        advancedRow.addView(folderButton);
        column.addView(advancedRow);

        // Small white logo pinned to the bottom-right corner, with the credit underneath
        LinearLayout badge = new LinearLayout(this);
        badge.setOrientation(LinearLayout.VERTICAL);
        badge.setGravity(Gravity.END);
        com.winlator.widget.KLogoView logo = new com.winlator.widget.KLogoView(this, R.drawable.kromo_logo);   // tap: liquid pour (Glyphy easter egg)
        logo.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(40)));   // same size as in the Glyphy app
        badge.addView(logo);
        TextView credit = new TextView(this);
        credit.setText("by kromo.designs");
        credit.setSingleLine(true);
        credit.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        credit.setTextColor(0xFF808080);
        credit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        credit.setTypeface(Typeface.MONOSPACE);
        credit.setPadding(0, dp(4), 0, 0);
        badge.addView(credit);
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        badgeParams.setMargins(0, 0, dp(16), dp(16));
        badge.setLayoutParams(badgeParams);

        // Play time, app version and build date, bottom-left, same style as the credit; tapping it opens the release notes
        TextView version = new TextView(this);
        versionView = version;
        updateVersionText();
        version.setTextColor(0xFF808080);
        version.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        version.setTypeface(Typeface.MONOSPACE);
        version.setLineSpacing(0, 1.2f);
        version.setOnClickListener((v) -> showReleaseNotes());   // hidden: tap the footer for the release notes
        FrameLayout.LayoutParams versionParams = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        versionParams.setMargins(dp(16), 0, 0, dp(16));
        version.setLayoutParams(versionParams);

        FrameLayout screen = new FrameLayout(this);
        screen.addView(scrollView);
        screen.addView(version);
        screen.addView(badge);
        // keep the badge above the navigation bar (the app draws edge-to-edge)
        screen.setOnApplyWindowInsetsListener((v, insets) -> {
            badgeParams.bottomMargin = dp(16) + insets.getSystemWindowInsetBottom();
            badgeParams.rightMargin = dp(16) + insets.getSystemWindowInsetRight();
            badge.setLayoutParams(badgeParams);
            versionParams.bottomMargin = dp(16) + insets.getSystemWindowInsetBottom();
            versionParams.leftMargin = dp(16) + insets.getSystemWindowInsetLeft();
            version.setLayoutParams(versionParams);
            return insets;
        });
        setContentView(screen);
    }

    private void showControlsHelp() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Touch controls")
            .setMessage(
                "Tap \u2014 advance text / click a menu item\n" +
                "Long-press or two-finger tap \u2014 open the game menu (Save, Load, Config, Title\u2026)\n" +
                "Swipe down \u2014 open the backlog / scroll to earlier lines; swipe up scrolls forward\n" +
                "Sideways drag \u2014 click and drag (volume sliders)\n" +
                "Back gesture / back button \u2014 Esc: hide the text window, close menus and the backlog\n\n" +
                "Left side bar: MENU = game menu, LOG = backlog, HIDE = hide text window\n" +
                "Right side bar: SKIP = toggle skip, AUTO = toggle auto mode, SYSTEM = keyboard / exit / settings, NEXT = next line\n" +
                "Three-finger tap \u2014 system menu")
            .setPositiveButton(android.R.string.ok, null)
            .show();
    }

    /** Release-notes style: every "\u2022 " line gets a small square bullet in the wordmark's blue, in its own
     *  column, with the text (including wrapped lines) indented past it. Write notes without dashes. */
    private CharSequence squareBullets(String text) {
        android.text.SpannableStringBuilder out = new android.text.SpannableStringBuilder();
        for (String line : text.split("\n", -1)) {
            if (out.length() > 0) out.append('\n');
            if (line.startsWith("\u2022 ")) {
                int start = out.length();
                out.append(line.substring(2));
                out.setSpan(new SquareBullet(dp(5), dp(14), 0xFF0A86D0), start, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            else out.append(line);
        }
        return out;
    }

    /** Hanging-indent bullet: a square of side `size` drawn in the margin, centred on the first line. */
    private static class SquareBullet implements android.text.style.LeadingMarginSpan {
        private final int size, indent, colour;

        SquareBullet(int size, int indent, int colour) {
            this.size = size;
            this.indent = indent;
            this.colour = colour;
        }

        @Override
        public int getLeadingMargin(boolean first) {
            return indent;
        }

        @Override
        public void drawLeadingMargin(android.graphics.Canvas c, android.graphics.Paint p, int x, int dir, int top, int baseline,
                                      int bottom, CharSequence text, int start, int end, boolean first, android.text.Layout layout) {
            if (((android.text.Spanned)text).getSpanStart(this) != start) return;   // first line of the paragraph only
            int keep = p.getColor();
            android.graphics.Paint.Style style = p.getStyle();
            p.setColor(colour);
            p.setStyle(android.graphics.Paint.Style.FILL);
            android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
            float mid = baseline + (fm.ascent + fm.descent) / 2f;
            c.drawRect(x, mid - size / 2f, x + dir * size, mid + size / 2f, p);
            p.setColor(keep);
            p.setStyle(style);
        }
    }

    private void showReleaseNotes() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Version " + BuildConfig.VERSION_NAME + ": developer notes")
            .setMessage(squareBullets(
                "NEW IN 1.5: ENGLISH PATCH INSTALLER\n" +
                "• Installs the English patch for you: put the patch download in your Download folder as it is (.zip, .7z or split parts) and tap PLAY. Every file is checked before it is used\n" +
                "• Fixed a crash in scenes with full-screen text (an error pop-up about the window's area, first seen in the classroom on day one)\n" +
                "• Full-screen text now fits inside a wider panel instead of running past its edges\n" +
                "• Fixed the full-length ending credits: the short-credits switch could overwrite the backup they are rebuilt from. Repaired automatically when the patch download is still on the phone\n\n" +
                "NEW IN 1.4: RABBITHOLE\n" +
                "\u2022 Public release: the app no longer carries any game files. Its patches are rebuilt on your phone from your own copy of the game\n" +
                "\u2022 Unlock all CGs & scenes switch (your save is never changed; turn it off to see your real progress)\n" +
                "\u2022 Short ending credits switch (on by default); SKIP stops at unread text; game kept on the phone's fast cores\n" +
                "\u2022 Total time played on the launcher\n" +
                "\u2022 New launcher artwork and icon\n\n" +
                "NEW IN 1.3\n" +
                "\u2022 Dialogue in a serif typeface with tighter letter spacing\n" +
                "\u2022 Speaker names in bold, coloured after each character's hair, aligned with the dialogue\n" +
                "\u2022 Save screen dates now gold (were hard-to-read navy)\n" +
                "\u2022 Larger handwritten poem in the opening\n" +
                "\u2022 Pitch-black launcher; dialogue box sits slightly lower\n" +
                "Known issues: Load/Save opens on page 2; text shadow still subtle\n\n" +
                "Changes since v1.0\n\n" +
                "DIALOGUE\n" +
                "\u2022 Black text box, nearly solid, with a soft halftone pattern and a black feather\n" +
                "\u2022 White text in a slightly lighter weight, with letters set a touch closer\n" +
                "\u2022 Wide black shadow around the text, readable even with window transparency set high\n\n" +
                "MENUS\n" +
                "\u2022 Bottom menu buttons (Save, Load, Q.Save\u2026) in white; title menu buttons inverted to match\n" +
                "\u2022 Backlog in a dark panel; its lines now reach the scroll bar, and words no longer run together\n" +
                "\u2022 Save/Load: black date slots with white text and brighter, narrower gold dates; dark pop-ups and Yes/No buttons\n" +
                "\u2022 Page numbers on Save/Load, CG and Scene: bigger, spaced out, easier to tap, with shadows\n\n" +
                "EXTRAS\n" +
                "\u2022 EXTRA menu (CG Gallery, Scene, Music) always on the title screen; its contents still unlock as you play\n\n" +
                "START-UP\n" +
                "\u2022 About 28 seconds faster to the first screen (around 38 s instead of 66 s)\n" +
                "\u2022 Loading screen: the logo fills in as the game loads. Tap it for a glow and a short voice line (22 lines, shuffled)\n" +
                "\u2022 Option to skip the opening logo and content warning (on by default)\n\n" +
                "LAUNCHER\n" +
                "\u2022 New banner, kromo.designs logo, version and update date\n" +
                "\u2022 All launcher screens stay upright (portrait)\n" +
                "\u2022 Game folder is now the folder icon next to Advanced"))
            .setPositiveButton(android.R.string.ok, null)
            .show();
    }

    // ---------------------------------------------------------------- game folder

    private boolean hasStoragePermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
               ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean isGameDir(File dir) {
        return dir != null && dir.isDirectory() && findChild(dir, "BGI.exe") != null && findChild(dir, "sysprg.arc") != null;
    }

    /** Case-insensitive child lookup (copies made on Windows/macOS may differ in case). */
    private static File findChild(File dir, String name) {
        File exact = new File(dir, name);
        if (exact.exists()) return exact;
        String[] names = dir.list();
        if (names != null) {
            for (String n : names) if (n.equalsIgnoreCase(name)) return new File(dir, n);
        }
        return null;
    }

    private File locateGameDir() {
        ArrayList<File> candidates = new ArrayList<>();
        String saved = preferences.getString(PREF_GAME_DIR, null);
        if (saved != null) candidates.add(new File(saved));
        File storage = Environment.getExternalStorageDirectory();
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        for (String name : new String[]{"rabbit-hole", "Rabbithole", "SubaHibi", "Subahibi", "SubarashikiHibi", "Subarashiki Hibi HD", "SubarashikihibiHD"}) {
            candidates.add(new File(downloads, name));
            candidates.add(new File(storage, name));
            candidates.add(new File(storage, "Games/" + name));
        }
        for (File dir : candidates) if (isGameDir(dir)) return dir;
        return null;
    }

    // ---------------------------------------------------------------- English patch

    private final java.util.concurrent.ExecutorService patchExecutor = Executors.newSingleThreadExecutor();
    private int patchCheckId;
    private boolean installingPatch;

    private static File downloadsDir() {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
    }

    /** Checks the English patch off the UI thread (the first look hashes ~127 MB) and shows the result. */
    private void refreshPatchStatus(File dir) {
        final int id = ++patchCheckId;
        if (!installingPatch) setPatchText(0x99EBEBF5, "Checking the English patch…", false);
        patchExecutor.execute(() -> {
            EnglishPatchInstaller.Status s = EnglishPatchInstaller.check(this, dir, downloadsDir());
            runOnUiThread(() -> {
                if (id == patchCheckId && !installingPatch) showPatchStatus(s);
            });
        });
    }

    private void showPatchStatus(EnglishPatchInstaller.Status s) {
        if (s.total == 0) {
            setPatchText(0xFFF2C266, "⚠ Could not read the English patch list.", false);
        }
        else if (s.complete()) {
            setPatchText(0xFF6A9BE0, "✓ English patch installed", false);
        }
        else if (!s.sources.isEmpty()) {
            ArrayList<String> names = new ArrayList<>();
            for (File f : s.sources) if (names.size() < 2) names.add(f.getName());
            String more = s.sources.size() > 2 ? " and " + (s.sources.size() - 2) + " more" : "";
            int missing = s.total - s.installed;
            setPatchText(0xFF6A9BE0, s.installed == 0
                ? "✓ English patch found in " + String.join(", ", names) + more + "\nIt will be installed automatically when you tap PLAY."
                : "✓ " + missing + " English patch file" + (missing == 1 ? " is" : "s are") + " missing or damaged." +
                  "\nThey will be restored from " + String.join(", ", names) + more + " when you tap PLAY.", false);
        }
        else if (!s.unreadable.isEmpty()) {
            setPatchText(0xFFF2C266, "⚠ Can't open " + String.join(", ", s.unreadable) + " on the phone." +
                "\nPlease use the patch's .zip or .7z download instead, or extract it and put the folder in Download.\nTap here for help.", true);
        }
        else if (s.installed > 0) {
            setPatchText(0xFFF2C266, "⚠ English patch incomplete: " + (s.total - s.installed) + " of " + s.total + " files missing." +
                "\nPut the patch's downloaded files (.zip or .7z, no need to extract) in your Download folder and tap PLAY.\nTap here for help.", true);
        }
        else {
            setPatchText(0xFFF2C266, "⚠ English patch not found." +
                "\nDownload the Oneline English patch for Full Voice HD and put its files in your Download folder as they are (.zip or .7z, no need to extract). Rabbithole installs it when you tap PLAY." +
                "\nTap here for help.", true);
        }
    }

    private void setPatchText(int colour, String text, boolean helpLink) {
        patchView.setTextColor(colour);
        patchView.setText(text);
        patchView.setOnClickListener(helpLink ? (v) -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(GET_THE_GAME_URL)));
            }
            catch (Exception e) {
                showError("Open " + GET_THE_GAME_URL + " in a browser.");
            }
        } : null);
        patchView.setClickable(helpLink);
    }

    /** At PLAY: installs any missing patch files from the player's downloads. Runs on the launch thread. */
    private String installEnglishPatch(File dir, Handler handler) {
        EnglishPatchInstaller.Status s = EnglishPatchInstaller.check(this, dir, downloadsDir());
        if (s.complete() || s.sources.isEmpty()) return null;
        handler.post(() -> {
            installingPatch = true;
            setPatchText(0xFF6A9BE0, "Installing the English patch…", false);
        });
        EnglishPatchInstaller.Result r = EnglishPatchInstaller.install(this, dir, s, (done, total, source) -> {
            if (done % 10 == 0 || done == total) handler.post(() -> setPatchText(0xFF6A9BE0,
                "Installing the English patch… " + done + " / " + total + "\nfrom " + source, false));
        });
        handler.post(() -> installingPatch = false);
        if (r.stillMissing.isEmpty()) return "✓ English patch installed (" + r.installed + " files)";
        String why = r.problems.isEmpty() ? "" : " (" + r.problems.get(0) + ")";
        return "⚠ English patch: " + r.stillMissing.size() + " file(s) could not be installed" + why;
    }

    private com.winlator.widget.BannerView banner;
    private boolean bannerLoaded = false;

    /** Banner art from the player's own game: CG ev0001 (the opening rooftop scene under the moon, data02930.arc),
     *  cropped to 1280x410 around the moon and her face, as the launcher has always shown, cached in app storage. The APK itself only has original artwork,
     *  shown until a game folder is found. */
    private void loadGameBanner(File dir) {
        if (bannerLoaded || banner == null) return;
        bannerLoaded = true;
        final File cache = new File(getFilesDir(), "banner_ev0001.png");
        Executors.newSingleThreadExecutor().execute(() -> {
            android.graphics.Bitmap bmp = null;
            try {
                if (cache.isFile()) bmp = android.graphics.BitmapFactory.decodeFile(cache.getPath());
                if (bmp == null) {
                    File arc = null;
                    File[] files = dir.listFiles();
                    if (files != null) for (File f : files) if (f.getName().equalsIgnoreCase("data02930.arc")) arc = f;
                    byte[] raw = arc != null ? BgiCodec.arcEntry(arc, "ev0001") : null;
                    if (raw == null) return;
                    byte[] img = BgiCodec.decode(raw);
                    int w = (img[0] & 0xFF) | (img[1] & 0xFF) << 8, h = (img[2] & 0xFF) | (img[3] & 0xFF) << 8;
                    int top = 90, bh = 410;
                    if (w != 1280 || h < top + bh) return;
                    int[] argb = new int[w * bh];
                    for (int i = 0; i < argb.length; i++) {
                        int q = 16 + ((top * w) + i) * 4;
                        argb[i] = 0xFF000000 | (img[q + 2] & 0xFF) << 16 | (img[q + 1] & 0xFF) << 8 | (img[q] & 0xFF);
                    }
                    bmp = android.graphics.Bitmap.createBitmap(argb, w, bh, android.graphics.Bitmap.Config.ARGB_8888);
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(cache)) {
                        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                    }
                }
            }
            catch (Exception e) {
                return;
            }
            final android.graphics.Bitmap result = bmp;
            if (result != null) runOnUiThread(() -> banner.setBanner(result));
        });
    }

    private void refreshStatus() {
        if (!hasStoragePermission()) {
            statusView.setText("Storage permission is needed to read the game files. Tap Play to grant it.");
            patchView.setText("");
            return;
        }
        gameDir = locateGameDir();
        if (gameDir == null) {
            statusView.setText("Game files not found.\n\nCopy the whole game folder (the one containing BGI.exe, sysprg.arc and the data*.arc files) to:" +
                "\n\n    Internal storage/Download/rabbit-hole\n\n" +
                "or tap “Choose game folder”. The English patch can stay zipped in Download: Rabbithole installs it for you.");
            setPatchText(0x99EBEBF5, "Which game and patch? Tap here.", true);
            playButton.setEnabled(false);
            playButton.setAlpha(0.5f);
            return;
        }
        playButton.setEnabled(true);
        playButton.setAlpha(1f);
        loadGameBanner(gameDir);
        statusView.setText("GAME FOLDER\n" + gameDir.getPath());

        String patchStatus = preferences.getString(PREF_PATCH_STATUS, null);
        if (patchStatus != null) statusView.append("\n\n" + patchStatus);

        refreshPatchStatus(gameDir);
    }

    private void pickFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        startActivityForResult(intent, REQUEST_PICK_FOLDER);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_PICK_FOLDER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri treeUri = data.getData();
            String path = null;
            try {
                String docId = DocumentsContract.getTreeDocumentId(treeUri);
                String[] parts = docId.split(":", 2);
                if (parts.length == 2) {
                    if (parts[0].equalsIgnoreCase("primary")) path = Environment.getExternalStorageDirectory() + "/" + parts[1];
                    else path = "/storage/" + parts[0] + "/" + parts[1];
                }
            }
            catch (Exception e) {
                path = FileUtils.getFilePathFromUri(treeUri);
            }

            if (path != null && isGameDir(new File(path))) {
                preferences.edit().putString(PREF_GAME_DIR, path).apply();
                refreshStatus();
            }
            else {
                new AlertDialog.Builder(this)
                    .setTitle("Not a game folder")
                    .setMessage("That folder doesn't contain BGI.exe and sysprg.arc. Pick the folder the game was installed to on Windows.")
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STORAGE) refreshStatus();
    }

    // ---------------------------------------------------------------- launch

    private void startGame() {
        if (!hasStoragePermission()) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        refreshStatus();
        if (gameDir == null) return;

        if (RootFSInstaller.isInstallNeeded(this)) {
            // First run: unpacks the Linux/Wine runtime (~400 MB) into app storage.
            RootFSInstaller.install(this, this::prepareContainerAndLaunch);
        }
        else prepareContainerAndLaunch();
    }

    private void prepareContainerAndLaunch() {
        final ContainerManager manager = new ContainerManager(this);
        Container container = manager.getContainerById(preferences.getInt(PREF_CONTAINER_ID, -1));
        if (container != null) {
            finishSetupAndLaunch(manager, container);
            return;
        }

        showLoading();
        try {
            JSONObject data = new JSONObject();
            data.put("name", "Subarashiki Hibi HD");
            data.put("screenSize", GAME_SCREEN_SIZE);
            data.put("envVars", Container.DEFAULT_ENV_VARS);
            data.put("wincomponents", GAME_WINCOMPONENTS);
            data.put("drives", Container.DEFAULT_DRIVES);
            data.put("graphicsDriver", com.winlator.container.GraphicsDrivers.getDefaultDriver(this));
            manager.createContainerAsync(data, (created) -> {
                hideLoading();
                if (created == null) {
                    showError("Could not create the Wine container. Check free storage space (about 1.5 GB is needed).");
                    return;
                }
                preferences.edit().putInt(PREF_CONTAINER_ID, created.id).apply();
                finishSetupAndLaunch(manager, created);
            });
        }
        catch (JSONException e) {
            hideLoading();
            showError(e.toString());
        }
    }

    private void finishSetupAndLaunch(ContainerManager manager, Container container) {
        showLoading();
        final File dir = gameDir;
        final Handler handler = new Handler(Looper.getMainLooper());
        Executors.newSingleThreadExecutor().execute(() -> {
            String error = null;
            try {
                // English patch from the player's downloads, if it isn't installed yet. Must come before GamePatcher,
                // whose phone changes are made against the patch's files.
                String englishStatus = installEnglishPatch(dir, handler);

                // Phone text patches (proportional 1.5x English, wider dialogue box, word wrap).
                GamePatcher.Result pr = GamePatcher.apply(this, dir, !preferences.getBoolean(PREF_SKIP_INTROS, true), preferences.getBoolean(PREF_UNLOCK_ALL, false),
                        preferences.getBoolean(PREF_SHORT_CREDITS, true));
                String status = pr.problems.isEmpty()
                    ? "\u2713 Phone text patches applied (" + (pr.patched + pr.alreadyDone) + " files)"
                    : "\u26A0 " + pr.problems.size() + " file(s) could not be patched: " + String.join("; ", pr.problems.subList(0, Math.min(3, pr.problems.size())));
                if (englishStatus != null) status = englishStatus + "\n" + status;
                preferences.edit().putString(PREF_PATCH_STATUS, status).apply();

                RootFS rootFS = RootFS.find(this);
                ensureJapaneseLocale(rootFS);

                // Japanese system locale -> code page 932 (Shift-JIS), which BGI needs for its text and file names.
                String locPath = new File(rootFS.getRootDir(), "usr/lib/locale").getPath();
                String envVars = Container.DEFAULT_ENV_VARS + " LC_ALL=ja_JP.UTF-8 LANG=ja_JP.UTF-8 LOCPATH=" + locPath + " WINEDEBUG=" + WINEDEBUG;
                container.setEnvVars(envVars);
                container.setScreenSize(GAME_SCREEN_SIZE);

                // Make the game folder reachable as its own drive (G:) as well as through D: (Download).
                String drives = Container.DEFAULT_DRIVES;
                if (!dir.getPath().startsWith(com.winlator.core.AppUtils.DIRECTORY_DOWNLOADS)) drives += "G:" + dir.getPath();
                container.setDrives(drives);

                int setupDone = 0;
                try { setupDone = Integer.parseInt(container.getExtra("subahibiSetup", "0")); }
                catch (NumberFormatException e) {}
                if (setupDone < 2) {
                    // Adreno GPUs: use Winlator's bundled Turnip Vulkan driver. The generic Vortek
                    // passthrough crashes inside vkCreateInstance on Adreno 7xx (Android 16+ drivers).
                    container.setGraphicsDriver(com.winlator.container.GraphicsDrivers.getDefaultDriver(this));
                    container.setDXWrapper(com.winlator.container.DXWrappers.DXVK);
                }
                if (setupDone < 8) {
                    // The "Stability" box64 preset (set while troubleshooting) is the slowest; use Winlator's default.
                    container.setBox64Preset(com.winlator.box64.Box64Preset.PERFORMANCE);
                }
                if (setupDone < 14) {
                    // v3: bold reading font replaces IPAGothic; v4: wider Latin; v5: Roboto Mono; v6: proportional Roboto, half-width xAvgCharWidth; v7: Roboto Medium; v10: Roboto wght 350; v11: Times New Roman trial.
                    installFonts(container);
                    appendRegistry(container);
                }
                if (setupDone < 15) {
                    // Keep the game on the big cores (3-7: 2.4/2.8 GHz) - its image-decoding thread pool waits for the
                    // slowest thread, and threads landing on the 1.8 GHz little cores made skip speed uneven.
                    container.setCPUList("3,4,5,6,7");
                    container.setCPUListWoW64("3,4,5,6,7");
                }
                container.putExtra("subahibiSetup", SETUP_VERSION);
                container.saveData();
            }
            catch (Exception e) {
                error = e.toString();
            }

            final String finalError = error;
            handler.post(() -> {
                // keep "LOADING" on the button while the game screen opens (reset in onResume when we come back)
                if (finalError != null) {
                    hideLoading();
                    showError(finalError);
                    return;
                }
                File exe = findChild(dir, "BGI.exe");
                Intent intent = new Intent(this, XServerDisplayActivity.class);
                intent.putExtra("container_id", container.id);
                intent.putExtra("exec_path", exe.getPath());
                intent.putExtra(EXTRA_GAME_MODE, true);
                startActivity(intent);
            });
        });
    }

    /**
     * The bundled glibc only ships en_US/pt_BR/ru_RU locales. Wine only needs setlocale("ja_JP.UTF-8")
     * to succeed so it picks the Japanese system locale (ACP 932); the UTF-8 LC_* data itself is
     * locale-neutral for that purpose, so a copy of en_US.utf8 under the ja_JP name is sufficient.
     */
    private static void ensureJapaneseLocale(RootFS rootFS) {
        File localeDir = new File(rootFS.getRootDir(), "usr/lib/locale");
        File ja = new File(localeDir, "ja_JP.utf8");
        File en = new File(localeDir, "en_US.utf8");
        if (!new File(ja, "LC_CTYPE").exists() && en.isDirectory()) {
            ja.mkdirs();
            FileUtils.copy(en, ja);
        }
    }

    private void installFonts(Container container) throws IOException {
        File fontsDir = new File(container.getRootDir(), ".wine/drive_c/windows/Fonts");
        if (!fontsDir.isDirectory() && !fontsDir.mkdirs()) throw new IOException("Cannot create " + fontsDir);
        for (String font : FONT_FILES) {
            File dst = new File(fontsDir, font);
            FileUtils.copy(this, "subahibi/fonts/" + font, dst);  // overwrite: font may have been updated
        }
    }

    /** Wine .reg strings: non-ASCII as \x{XXXX}, backslash and quote escaped. */
    private static String regString(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' || c == '"') sb.append('\\').append(c);
            else if (c < 0x20 || c > 0x7e) sb.append(String.format(Locale.ENGLISH, "\\x%04x", (int)c));
            else sb.append(c);
        }
        return sb.toString();
    }

    private static String regKeyHeader(String key) {
        long ticks1601To1970 = 86400L * (369 * 365 + 89) * 10000000;
        long now = System.currentTimeMillis() * 10000 + ticks1601To1970;
        return "\n[" + key.replace("\\", "\\\\") + "] " + (System.currentTimeMillis() / 1000) +
               String.format(Locale.ENGLISH, "\n#time=%x\n", now);
    }

    private static void appendRegistry(Container container) throws IOException {
        File userReg = new File(container.getRootDir(), ".wine/user.reg");
        StringBuilder sb = new StringBuilder();

        // Font aliases: Wine exposes these as real families, so CreateFont/EnumFontFamilies for
        // "MS Gothic" etc. resolve to the IPA fonts, which share MS Gothic/Mincho's glyph widths.
        // That keeps the English patch's line breaks and character spacing exactly as on Windows.
        sb.append(regKeyHeader("Software\\Wine\\Fonts\\Replacements"));
        for (String[] r : FONT_REPLACEMENTS) sb.append('"').append(regString(r[0])).append("\"=\"").append(regString(r[1])).append("\"\n");

        // Grayscale anti-aliasing: smooth glyph edges without colour fringes when the frame is scaled.
        sb.append(regKeyHeader("Control Panel\\Desktop"));
        sb.append("\"FontSmoothing\"=\"2\"\n");
        sb.append("\"FontSmoothingType\"=dword:00000001\n");
        sb.append("\"FontSmoothingGamma\"=dword:00000578\n");

        try (FileWriter writer = new FileWriter(userReg, true)) {
            writer.write(sb.toString());
        }
    }

    private void showError(String message) {
        new AlertDialog.Builder(this)
            .setTitle("Couldn't start the game")
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show();
    }
}
