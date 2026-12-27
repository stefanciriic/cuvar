package com.cuvar.app.ui;

import com.cuvar.app.R;
import com.cuvar.app.i18n.Lang;
import com.cuvar.app.i18n.Translit;
import com.cuvar.app.unlock.Quiz;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.EditText;
import android.widget.TextView;

/** Colors and small helpers for building screens without XML. */
public final class Ui {
    // App screen colors; theme() sets them to light or dark before each screen is drawn.
    public static int BG;
    public static int CARD;
    public static int INK;
    public static int MUTED;
    public static int ACCENT;
    public static int ACCENT_DOWN;
    public static int SOFT;
    public static int SOFT_DOWN;
    public static int LINE;
    public static int DANGER; // text of a destructive action, on CARD
    public static boolean dark;

    static {
        palette(false);
    }

    // The block screen is always dark, whatever theme is chosen.
    public static final int NIGHT = 0xFF12161F;
    public static final int NIGHT_KEY = 0xFF232A38;
    public static final int NIGHT_KEY_DOWN = 0xFF38425A;
    public static final int NIGHT_MUTED = 0xFFB6BDCB;
    public static final int NIGHT_ACCENT = 0xFFFF8A4C;

    /** Theme choice in settings. */
    public static final int THEME_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;
    public static final String[] THEME_NAMES = {"Kao telefon", "Svetla", "Tamna"};

    private Ui() {
    }

    private static void palette(boolean night) {
        dark = night;
        if (night) {
            BG = 0xFF12151C;
            CARD = 0xFF1D222D;
            INK = 0xFFECEEF2;
            MUTED = 0xFF9AA3B2;
            ACCENT = 0xFFF26B2A;
            ACCENT_DOWN = 0xFFC9551E;
            SOFT = 0xFF2A303D;
            SOFT_DOWN = 0xFF3A4252;
            LINE = 0xFF2E3442;
            DANGER = 0xFFFF6B6B;
        } else {
            BG = 0xFFF3EFE7;
            CARD = 0xFFFFFFFF;
            INK = 0xFF1D2433;
            MUTED = 0xFF6B7280;
            ACCENT = 0xFFD9480F;
            ACCENT_DOWN = 0xFFB23A0A;
            SOFT = 0xFFE9E3D6;
            SOFT_DOWN = 0xFFD9D1C0;
            LINE = 0xFFE5E0D5;
            DANGER = 0xFFC62828;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("ui", Context.MODE_PRIVATE);
    }

    /** Starts reading appearance settings in the background (Android loads them on its own thread), before the first screen. */
    public static void warmUp(Context c) {
        prefs(c);
    }

    public static int themeChoice(Context c) {
        return prefs(c).getInt("theme", THEME_SYSTEM);
    }

    public static void setThemeChoice(Context c, int choice) {
        prefs(c).edit().putInt("theme", choice).apply();
    }

    /** Whether the screen should be dark: by the choice in settings or by the phone's theme. */
    public static boolean wantsDark(Context c) {
        int choice = themeChoice(c);
        if (choice == THEME_SYSTEM) {
            int mode = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return mode == Configuration.UI_MODE_NIGHT_YES;
        }
        return choice == THEME_DARK;
    }

    /** Called at the start of onCreate, before super.onCreate: picks colors and the system theme. */
    public static void theme(Activity a) {
        loadScript(a);
        palette(wantsDark(a));
        a.setTheme(dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
    }

    /** Style for system dialogs (e.g. time picker) in the colors of the current theme. */
    public static int dialogStyle() {
        return dark ? R.style.CuvarDialogDark : R.style.CuvarDialog;
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    public static Drawable pressable(int normal, int pressed, float radius) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(pressed, radius));
        s.addState(new int[]{}, round(normal, radius));
        return s;
    }

    /** Label that shows itself in Cyrillic when Cyrillic is chosen (after every setText too). */
    public static final class Label extends TextView {
        public Label(Context c) {
            super(c);
        }

        @Override
        public void setText(CharSequence text, BufferType type) {
            super.setText(cyr(text), type);
        }

        /** Text without translation (e.g. a language name, which is already in its own language). */
        public void setRaw(CharSequence text) {
            super.setText(text, BufferType.NORMAL);
        }
    }

    /**
     * Text in the chosen language: English or German (Lang, translations in assets/en.tsv and de.tsv)
     * or Serbian in Cyrillic (Translit).
     * App names and addresses stay as they are.
     */
    public static CharSequence cyr(CharSequence s) {
        if (s == null || s.length() == 0 || (!Lang.translated && !Translit.cyrillic)) return s;
        if (!(s instanceof android.text.Spanned)) return cyr(s.toString());
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(s);
        if (Lang.translated) {
            java.util.List<Lang.Edit> edits = Lang.edits(s.toString());
            for (int i = edits.size() - 1; i >= 0; i--) b.replace(edits.get(i).start, edits.get(i).end, edits.get(i).repl);
        } else {
            java.util.List<Translit.Edit> edits = Translit.edits(s.toString());
            for (int i = edits.size() - 1; i >= 0; i--) b.replace(edits.get(i).start, edits.get(i).end, edits.get(i).repl);
        }
        return b;
    }

    public static String cyr(String s) {
        if (s == null) return null;
        if (Lang.translated) return Lang.translate(s);
        return Translit.cyrillic ? Translit.toCyrillic(s) : s;
    }

    /** Message at the bottom of the screen (long), in the chosen language. */
    public static void toast(Context c, String text) {
        android.widget.Toast.makeText(c, cyr(text), android.widget.Toast.LENGTH_LONG).show();
    }

    /** Short message at the bottom of the screen, in the chosen language. */
    public static void toastShort(Context c, String text) {
        android.widget.Toast.makeText(c, cyr(text), android.widget.Toast.LENGTH_SHORT).show();
    }

    public static final String LANG_LATIN = "sr";
    public static final String LANG_CYRILLIC = "sr-Cyrl";
    public static final String LANG_ENGLISH = "en";
    public static final String LANG_GERMAN = "de";

    /** What to solve before the code: quizzes, one of the games, a random game or random game/quiz. */
    public static final String CHALLENGE_QUIZ = "quiz";
    public static final String CHALLENGE_NUMBERS = "numbers";
    public static final String CHALLENGE_ARROWS = "arrows";
    public static final String CHALLENGE_COLOR = "color";
    public static final String CHALLENGE_ODD = "odd";
    public static final String CHALLENGE_MEMORY = "memory";
    public static final String CHALLENGE_SEQUENCE = "sequence";
    public static final String CHALLENGE_GAMES = "games";
    public static final String CHALLENGE_MIX = "mix";
    public static final String[] CHALLENGES = {CHALLENGE_QUIZ, CHALLENGE_NUMBERS, CHALLENGE_ARROWS, CHALLENGE_COLOR,
            CHALLENGE_ODD, CHALLENGE_MEMORY, CHALLENGE_SEQUENCE, CHALLENGE_GAMES, CHALLENGE_MIX};
    /** All games (for a random pick). */
    public static final String[] GAMES = {CHALLENGE_NUMBERS, CHALLENGE_ARROWS, CHALLENGE_COLOR, CHALLENGE_ODD, CHALLENGE_MEMORY,
            CHALLENGE_SEQUENCE};

    public static String unlockChallenge(Context c) {
        String ch = prefs(c).getString("challenge", null);
        if ("sum".equals(ch)) return CHALLENGE_ARROWS; // arithmetic was replaced by arrows
        for (String k : CHALLENGES) if (k.equals(ch)) return k;
        return CHALLENGE_QUIZ;
    }

    public static void setUnlockChallenge(Context c, String challenge) {
        prefs(c).edit().putString("challenge", challenge).apply();
    }

    public static String langChoice(Context c) {
        SharedPreferences p = prefs(c);
        String l = p.getString("lang", null);
        if (l != null) return l;
        return p.getBoolean("cyrillic", false) ? LANG_CYRILLIC : LANG_LATIN;
    }

    public static void setLang(Context c, String lang) {
        prefs(c).edit().putString("lang", lang).apply();
        loadScript(c);
    }

    public static void loadScript(Context c) {
        String l = langChoice(c);
        Translit.cyrillic = LANG_CYRILLIC.equals(l);
        boolean de = LANG_GERMAN.equals(l);
        boolean tr = de || LANG_ENGLISH.equals(l);
        if (tr && !Lang.loaded(l)) {
            // German is loaded on top of English: text without a German line stays English
            try (java.io.Reader en = asset(c, "en.tsv"); java.io.Reader ger = de ? asset(c, "de.tsv") : null) {
                if (de) Lang.load(l, en, ger);
                else Lang.load(l, en);
            } catch (Exception e) {
                tr = false;
                de = false;
            }
        }
        Lang.translated = tr;
        Lang.german = de;
        Quiz.translated = tr;
    }

    private static java.io.Reader asset(Context c, String name) throws java.io.IOException {
        return new java.io.InputStreamReader(c.getAssets().open(name), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Language for dates and days of the week. */
    public static java.util.Locale locale() {
        if (Lang.german) return java.util.Locale.GERMAN;
        return Lang.translated ? java.util.Locale.ENGLISH
                : new java.util.Locale.Builder().setLanguage("sr").setScript("Latn").build();
    }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new Label(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) {
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        return t;
    }

    public static TextView button(Context c, String label, boolean primary) {
        TextView t = text(c, label, 16, primary ? 0xFFFFFFFF : INK, true);
        t.setGravity(Gravity.CENTER);
        t.setAllCaps(false);
        t.setMinHeight(dp(c, 52));
        t.setMinimumWidth(dp(c, 52));
        styleButton(c, t, primary);
        int p = dp(c, 15);
        t.setPadding(p, p, p, p);
        return t;
    }

    /** Button color: primary (orange, e.g. selected) or secondary. */
    public static void styleButton(Context c, TextView t, boolean primary) {
        t.setTextColor(primary ? 0xFFFFFFFF : INK);
        float r = dp(c, 14);
        t.setBackground(primary ? pressable(ACCENT, ACCENT_DOWN, r) : pressable(SOFT, SOFT_DOWN, r));
    }

    /** Small status tag: colored text on a faint background of the same color. */
    public static TextView badge(Context c, String label, int color) {
        TextView t = text(c, label, 12, color, true);
        t.setBackground(round((color & 0x00FFFFFF) | 0x2E000000, dp(c, 10)));
        t.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        return t;
    }

    /** Section heading: spaced small letters, dimmed color. */
    public static TextView section(Context c, String label) {
        TextView t = caps(c, label, 12, MUTED);
        t.setPadding(dp(c, 4), 0, 0, 0);
        return t;
    }

    /** Spaced uppercase label. Translate first (the table row is the text as in code), then uppercase. */
    public static TextView caps(Context c, String label, float sp, int color) {
        Label t = (Label) text(c, "", sp, color, true);
        t.setRaw(cyr(label).toUpperCase(java.util.Locale.ROOT));
        t.setLetterSpacing(0.15f);
        return t;
    }

    public static LinearLayout.LayoutParams wrap(Context c, int leftDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(c, leftDp);
        return lp;
    }

    /** "1 aplikacija", "3 aplikacije", "5 aplikacija" (Serbian plural). */
    public static String count(int n, String one, String few, String many) {
        if (Lang.translated) return n + " " + Lang.get(n == 1 ? one : few);
        int d = n % 10, dd = n % 100;
        if (d == 1 && dd != 11) return n + " " + one;
        if (d >= 2 && d <= 4 && (dd < 12 || dd > 14)) return n + " " + few;
        return n + " " + many;
    }

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static final String[] TABS = {"Danas", "Pravila", "Statistika"};

    /** Bottom bar with the main screen tabs; onTab gets the index of the tapped tab. */
    public static LinearLayout bottomBar(Context c, int active, java.util.function.IntConsumer onTab) {
        LinearLayout bar = column(c);
        View line = new View(c);
        line.setBackgroundColor(LINE);
        bar.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1));
        LinearLayout row = row(c);
        row.setBackgroundColor(CARD);
        row.setPadding(dp(c, 8), dp(c, 4), dp(c, 8), dp(c, 4));
        row.setElevation(dp(c, 3));
        for (int i = 0; i < TABS.length; i++) {
            final int tab = i;
            LinearLayout cell = column(c);
            cell.setGravity(android.view.Gravity.CENTER);
            cell.setMinimumHeight(dp(c, 64));
            cell.setContentDescription(cyr(TABS[i]) + (i == active ? cyr(", izabrano") : ""));
            cell.setFocusable(true);
            int p = dp(c, 10);
            cell.setPadding(0, p, 0, p);
            View mark = new View(c);
            mark.setBackground(round(i == active ? ACCENT : 0x00000000, dp(c, 2)));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(c, 28), dp(c, 4));
            mlp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
            cell.addView(mark, mlp);
            TextView t = text(c, TABS[i], 14, i == active ? ACCENT : MUTED, true);
            t.setGravity(android.view.Gravity.CENTER);
            cell.addView(t, fill(c, 6));
            int selectedBg = (ACCENT & 0x00FFFFFF) | 0x16000000;
            cell.setBackground(pressable(i == active ? selectedBg : CARD, SOFT, dp(c, 14)));
            cell.setSelected(i == active);
            if (i != active) cell.setOnClickListener(v -> onTab.accept(tab));
            row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        bar.addView(row);
        return bar;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = column(c);
        l.setBackground(round(CARD, dp(c, 18)));
        l.setElevation(dp(c, 2));
        l.setClipToOutline(true);
        int p = dp(c, 18);
        l.setPadding(p, p, p, p);
        return l;
    }

    /** Full width, height by content, with a top margin. */
    public static LinearLayout.LayoutParams fill(Context c, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, topDp);
        return lp;
    }

    /**
     * System bar colors and the space around them. Since Android 15 the screen goes under the status and
     * navigation bars (full screen), so the content is padded by exactly the bars and the keyboard.
     */
    @SuppressWarnings("deprecation")
    public static void styleWindow(Activity a) {
        Window w = a.getWindow();
        w.getDecorView().setBackgroundColor(BG);
        if (Build.VERSION.SDK_INT < 35) {
            w.setStatusBarColor(BG);
            w.setNavigationBarColor(BG);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController ic = w.getInsetsController();
            if (ic != null) {
                int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ic.setSystemBarsAppearance(dark ? 0 : light, light);
            }
        } else {
            w.getDecorView().setSystemUiVisibility(dark ? 0
                    : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        if (Build.VERSION.SDK_INT >= 35) {
            View content = a.findViewById(android.R.id.content);
            content.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets b = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(b.left, b.top, b.right, b.bottom);
                return WindowInsets.CONSUMED;
            });
        }
    }

    public static String fmt(long ms) {
        long min = ms / 60000L;
        if (min >= 60) {
            return (min / 60) + " h " + (min % 60) + " min";
        }
        if (min >= 1) {
            return min + " min";
        }
        return (ms / 1000L) + " s";
    }

    /** The entered number, or null if invalid (an error doesn't become zero: zero changes the rule). */
    public static Integer nonNegativeNumber(EditText field) {
        try {
            int value = Integer.parseInt(field.getText().toString().trim());
            if (value < 0) throw new NumberFormatException();
            field.setError(null);
            return value;
        } catch (Exception e) {
            field.setError(cyr("Unesi ceo broj od 0 do 2147483647"));
            field.requestFocus();
            return null;
        }
    }

    /** Card with several rows separated by a thin line. */
    public static LinearLayout group(android.content.Context c) {
        LinearLayout box = Ui.column(c);
        box.setBackground(Ui.round(Ui.CARD, Ui.dp(c, 18)));
        box.setClipToOutline(true);
        return box;
    }

    /** One row of a group; without onClick it only shows the value (no arrow, not tappable). */
    public static void groupRow(android.content.Context c, LinearLayout group, String title, String sub, View.OnClickListener onClick) {
        if (group.getChildCount() > 0) {
            View line = new View(c);
            line.setBackgroundColor(Ui.LINE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1);
            lp.leftMargin = Ui.dp(c, 18);
            group.addView(line, lp);
        }
        LinearLayout row = Ui.row(c);
        if (onClick != null) row.setBackground(Ui.pressable(Ui.CARD, Ui.SOFT, 0));
        int p = Ui.dp(c, 16);
        row.setPadding(Ui.dp(c, 18), p, p, p);
        LinearLayout texts = Ui.column(c);
        texts.addView(Ui.text(c, title, 16, Ui.INK, true));
        texts.addView(Ui.text(c, sub, 13, Ui.MUTED, false), Ui.fill(c, 2));
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (onClick != null) {
            row.addView(Ui.text(c, "›", 24, Ui.ACCENT, false), Ui.wrap(c, 12));
            row.setOnClickListener(onClick);
        }
        group.addView(row, Ui.fill(c, 0));
    }
}
