package com.cuvar.app.ui;

import com.cuvar.app.BuildConfig;
import com.cuvar.app.GuardService;
import com.cuvar.app.data.Store;
import com.cuvar.app.guard.ErrorLog;
import com.cuvar.app.guard.GuardDiagnostics;
import com.cuvar.app.guard.LoadMeter;
import com.cuvar.app.i18n.Lang;
import com.cuvar.app.i18n.Translit;
import com.cuvar.app.rules.DayLimit;
import com.cuvar.app.unlock.NumberGame;
import com.cuvar.app.unlock.NumberGameView;
import com.cuvar.app.unlock.QuickGame;
import com.cuvar.app.unlock.QuickGameView;

import android.app.Activity;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** Windows from the home screen: settings (theme, language, privacy) and whole-phone rules (daily limit, night, protection). */
public final class SettingsSheets {
    private final Activity a;
    private final Store store;
    private final Runnable refresh; // refreshes the home screen after a change

    public SettingsSheets(Activity a, Store store, Runnable refresh) {
        this.a = a;
        this.store = store;
        this.refresh = refresh;
    }

    /** Gear: theme, privacy and version. */
    public void showSettings() {
        LinearLayout box = Ui.column(a);
        LinearLayout g = Ui.group(a);
        Sheet sheet = new Sheet(a, "Podešavanja").view(box).secondary("Zatvori", null);
        Ui.groupRow(a, g, "Tema", Ui.THEME_NAMES[Ui.themeChoice(a)], v -> {
            sheet.dismiss();
            chooseTheme();
        });
        Ui.groupRow(a, g, "Jezik", langName(Ui.langChoice(a)), v -> {
            sheet.dismiss();
            chooseScript();
        });
        Ui.groupRow(a, g, "Pre otključavanja", challengeName(Ui.unlockChallenge(a)), v -> {
            sheet.dismiss();
            chooseChallenge();
        });
        Ui.groupRow(a, g, "Opterećenje telefona", "Koliko Čuvar troši procesor i memoriju", v -> {
            sheet.dismiss();
            showLoad();
        });
        Ui.groupRow(a, g, "Privatnost", "Šta Čuvar vidi i gde se čuva", v -> {
            sheet.dismiss();
            showPrivacy();
        });
        box.addView(g);
        TextView version = Ui.text(a, "Verzija " + BuildConfig.VERSION_NAME, 12, Ui.MUTED, false);
        version.setGravity(Gravity.CENTER);
        box.addView(version, Ui.fill(a, 14));
        sheet.show();
    }

    public void chooseTheme() {
        LinearLayout box = Ui.column(a);
        Sheet sheet = new Sheet(a, "Tema").view(box).secondary("Zatvori", null);
        int current = Ui.themeChoice(a);
        for (int i = 0; i < Ui.THEME_NAMES.length; i++) {
            final int choice = i;
            TextView b = Ui.button(a, Ui.THEME_NAMES[i], i == current);
            b.setOnClickListener(v -> {
                sheet.dismiss();
                if (choice != Ui.themeChoice(a)) {
                    Ui.setThemeChoice(a, choice);
                    a.recreate();
                }
            });
            box.addView(b, Ui.fill(a, i == 0 ? 0 : 10));
        }
        sheet.show();
    }

    private static final String[] LANGS = {Ui.LANG_LATIN, Ui.LANG_CYRILLIC, Ui.LANG_ENGLISH, Ui.LANG_GERMAN};

    /** A language name is always in that language, so it can be found when the wrong one is chosen. */
    public static String langName(String lang) {
        if (Ui.LANG_ENGLISH.equals(lang)) return "English";
        if (Ui.LANG_GERMAN.equals(lang)) return "Deutsch";
        if (Ui.LANG_CYRILLIC.equals(lang)) return "Српски (ћирилица)";
        return "Srpski (latinica)";
    }

    public void chooseScript() {
        LinearLayout box = Ui.column(a);
        Sheet sheet = new Sheet(a, "Jezik").view(box).secondary("Zatvori", null);
        String current = Ui.langChoice(a);
        for (int i = 0; i < LANGS.length; i++) {
            final String lang = LANGS[i];
            TextView b = Ui.button(a, "", lang.equals(current));
            ((Ui.Label) b).setRaw(langName(lang)); // the name is already in its own language
            b.setOnClickListener(v -> {
                sheet.dismiss();
                if (!lang.equals(Ui.langChoice(a))) {
                    Ui.setLang(a, lang);
                    a.recreate();
                }
            });
            box.addView(b, Ui.fill(a, i == 0 ? 0 : 10));
        }
        if (!Lang.translated) {
            box.addView(Ui.text(a, "Nazivi aplikacija i adrese sajtova ostaju latinicom. Adresu sajta možeš da ukucaš i ćirilicom.",
                    13, Ui.MUTED, false), Ui.fill(a, 12));
        }
        sheet.show();
    }

    public static String challengeName(String challenge) {
        if (Ui.CHALLENGE_NUMBERS.equals(challenge)) return "Igrica: brojevi redom";
        QuickGame.Kind k = QuickGameView.kind(challenge);
        if (k != null) return QuickGameView.name(k);
        if (Ui.CHALLENGE_GAMES.equals(challenge)) return "Nasumična igrica";
        if (Ui.CHALLENGE_MIX.equals(challenge)) return "Nasumično: igrica ili pitalice";
        return "Pitalice";
    }

    /** Quizzes or a game before entering the code. */
    public void chooseChallenge() {
        LinearLayout box = Ui.column(a);
        Sheet sheet = new Sheet(a, "Pre otključavanja").view(box).secondary("Zatvori", null);
        String current = Ui.unlockChallenge(a);
        String[] all = Ui.CHALLENGES;
        TextView[] buttons = new TextView[all.length];
        for (int i = 0; i < all.length; i++) {
            final String ch = all[i];
            TextView b = Ui.button(a, challengeName(ch), ch.equals(current));
            buttons[i] = b;
            // The window stays open: the choice is only marked, and it closes with the Zatvori button.
            b.setOnClickListener(Safe.click("challenge", v -> {
                Ui.setUnlockChallenge(a, ch);
                for (int j = 0; j < all.length; j++) Ui.styleButton(a, buttons[j], all[j].equals(ch));
            }));
            box.addView(b, Ui.fill(a, i == 0 ? 0 : 10));
        }
        // Try the chosen game; with quizzes or a random choice, a random game.
        TextView play = Ui.button(a, "Probaj igricu", false);
        play.setOnClickListener(v -> {
            sheet.dismiss();
            String game = Ui.unlockChallenge(a);
            if (!java.util.Arrays.asList(Ui.GAMES).contains(game)) game = Ui.GAMES[new java.util.Random().nextInt(Ui.GAMES.length)];
            QuickGame.Kind k = QuickGameView.kind(game);
            if (k != null) QuickGameView.practice(a, k);
            else NumberGameView.practice(a);
        });
        box.addView(play, Ui.fill(a, 18));
        box.addView(Ui.text(a, "Brojevi redom: tapni brojeve od 1 do " + NumberGame.SIZE + " redom za "
                + NumberGame.TIME_MS / 1000 + " s. Pogrešan broj ili isteklo vreme vraća na početak.",
                13, Ui.MUTED, false), Ui.fill(a, 12));
        box.addView(Ui.text(a, "Strelice, boje, uljez, pamćenje i niz: nekoliko brzih zadataka redom. Greška ili isteklo vreme vraća na početak.",
                13, Ui.MUTED, false), Ui.fill(a, 8));
        box.addView(Ui.text(a, "Svako sledeće otključavanje u danu je teže, za sve aplikacije zajedno. Greške ne povećavaju težinu.",
                13, Ui.MUTED, false), Ui.fill(a, 8));
        sheet.show();
    }

    public String dayLimitSummary() {
        int limit = store.dayLimits.dayLimit();
        if (limit <= 0) return "Zajedničko vreme za aplikacije i sajtove sa sopstvenim pravilom (ne samo u režimu); kad ga potrošiš, zaključani su do ponoći";
        String s = DayLimit.label(limit) + " za aplikacije i sajtove sa sopstvenim pravilom, posle toga ništa ne otključava";
        if (store.dayLimits.dayLimitOffFrom() != null) s += " · isključivanje je zakazano";
        return s;
    }

    /** Note when app and site limits together exceed the total limit. */
    private static String overNote(int itemsTotal, int limit) {
        return itemsTotal > limit ? "\n\n" + "Limiti aplikacija i sajtova zajedno: " + DayLimit.label(itemsTotal)
                + ", više od ukupnog limita." : "";
    }

    /** Choosing total limit: lower applies now, raising once a day by part of it until midnight,
     *  off is requested 06–10 and applies tomorrow at 06:00. */
    public void chooseDayLimit() {
        final int limit = store.dayLimits.dayLimit();
        final int base = store.dayLimits.baseDayLimit();
        final String offFrom = store.dayLimits.dayLimitOffFrom();
        boolean offTomorrow = offFrom != null;
        LinearLayout box = Ui.column(a);
        String intro = "Računa se samo vreme u aplikacijama i na sajtovima sa sopstvenim pravilom "
                + "(zaključani, ograničeni, otvaranja, u komadu). Ono što je samo u režimu, mape, pozivi i sve ostalo ne troši limit. "
                + "Kad se limit potroši, sve zaključane i ograničene aplikacije i sajtovi ostaju zaključani "
                + "do ponoći: bez dnevne šifre i hitnog otključavanja. Upozorenje stiže "
                + DayLimit.WARN_MS / 60000L + " min ranije.\n\n";
        intro += limit > 0
                ? "Manji limit važi odmah. Povećati se može jednom dnevno, najviše za "
                        + Math.round(DayLimit.raisePercent(base)) + " % (što je limit veći, to manje), "
                        + "i samo dok limit još nije potrošen. "
                        + "Povećanje važi samo za danas, do ponoći. "
                : "Izaberi limit. Posle toga se može smanjiti u svako doba, a povećati jednom dnevno, malo i samo za taj dan. ";
        intro += "Isključivanje limita se traži samo od 06:00 do 10:00 i važi sutra u 06:00.";
        intro += " Limit može biti najviše " + DayLimit.label(DayLimit.MAX) + ", ni povećanjem ne ide preko.";
        // Sum of app and site limits: lowering the total limit is not blocked, only noted.
        final int itemsTotal = store.limitsTotal(null, null);
        Sheet sheet = new Sheet(a, "Ukupni dnevni limit").message(intro).view(box).secondary("Zatvori", null);

        if (limit > 0) {
            box.addView(Sheet.label(a, "TRENUTNI LIMIT"), Ui.fill(a, 0));
            box.addView(Ui.text(a, DayLimit.label(limit), 28, Ui.INK, true), Ui.fill(a, 2));
            if (limit > base) {
                box.addView(Ui.text(a, "Povećan samo za danas, od ponoći opet važi " + DayLimit.label(base) + ".",
                        13, Ui.MUTED, false), Ui.fill(a, 4));
            }
            if (offTomorrow) {
                box.addView(Ui.text(a, "Isključuje se " + offFrom.substring(6, 8) + ". " + offFrom.substring(4, 6)
                        + "." + " u 06:00.", 13, Ui.MUTED, false), Ui.fill(a, 4));
            }

            boolean can = store.dayLimits.canRaiseDayLimit();
            final int add = DayLimit.maxRaise(limit);
            String raise = can ? "Povećaj za " + Ui.fmt(add * 60000L) + " → " + DayLimit.label(limit + add)
                    : limit >= DayLimit.MAX ? "Limit je na najvišem (" + DayLimit.label(DayLimit.MAX) + ")"
                    : store.dayLimits.dayLimitHitToday() ? "Limit je potrošen, danas se više ne povećava"
                    : "Povećanje je danas već iskorišćeno";
            TextView up = Ui.button(a, raise, can);
            up.setEnabled(can);
            up.setAlpha(can ? 1f : 0.5f);
            up.setOnClickListener(v -> {
                sheet.dismiss();
                confirm("Povećati limit?", "Limit ide sa " + DayLimit.label(limit) + " na " + DayLimit.label(limit + add)
                        + " samo za danas. Od ponoći opet važi " + DayLimit.label(base)
                        + ". Ovo je jedino povećanje danas i ne može se ponoviti do sutra.",
                        "Povećaj", () -> {
                            int added = store.dayLimits.raiseDayLimit();
                            Ui.toast(a, added > 0 ? "Limit je sada " + DayLimit.label(store.dayLimits.dayLimit())
                                    : "Povećanje je danas već iskorišćeno.");
                        });
            });
            box.addView(up, Ui.fill(a, 14));
            if (itemsTotal > limit) {
                box.addView(Ui.text(a, "Limiti aplikacija i sajtova zajedno: " + DayLimit.label(itemsTotal)
                        + ", više od ukupnog limita.", 13, Ui.MUTED, false), Ui.fill(a, 8));
            }
        }

        boolean header = false;
        for (final int min : DayLimit.CHOICES) {
            if (min <= 0 || (limit > 0 && min >= limit)) continue;
            if (!header && limit > 0) {
                box.addView(Sheet.label(a, "SMANJI LIMIT (VAŽI ODMAH)"), Ui.fill(a, 18));
                header = true;
            }
            String label = (limit > 0 ? "Smanji na " : "Postavi na ") + DayLimit.label(min)
                    + (min == DayLimit.SUGGESTED ? " (predlog)" : "");
            TextView b = Ui.button(a, label, false);
            final boolean wasFirst = box.getChildCount() == 0;
            b.setOnClickListener(v -> {
                sheet.dismiss();
                Runnable apply = () -> {
                    if (store.dayLimits.lowerDayLimit(min)) {
                        Ui.toast(a, "Limit je sada " + DayLimit.label(min));
                    }
                };
                if (limit <= 0) {
                    confirm("Uključiti limit od " + DayLimit.label(min) + "?",
                            "Važi odmah. Posle se može smanjiti u svako doba, a povećati samo jednom dnevno i malo "
                                    + "(sa " + DayLimit.label(min) + " najviše za " + Ui.fmt(DayLimit.maxRaise(min) * 60000L) + ")."
                                    + overNote(itemsTotal, min),
                            "Uključi", apply);
                } else {
                    confirm("Smanjiti limit na " + DayLimit.label(min) + "?",
                            "Limit postaje ukupno " + DayLimit.label(min) + " umesto " + DayLimit.label(limit)
                                    + ". Važi odmah i ne može se vratiti: posle toga se danas "
                                    + "može povećati najviše za " + Ui.fmt(DayLimit.maxRaise(min) * 60000L)
                                    + (store.dayLimits.canRaiseDayLimit() ? "." : ", a povećanje je danas već iskorišćeno.")
                                    + (store.dayLimits.dayLimitOffFrom() != null
                                            ? "\n\n" + "Zakazano isključivanje se poništava." : "")
                                    + overNote(itemsTotal, min),
                            "Smanji", apply);
                }
            });
            box.addView(b, Ui.fill(a, wasFirst ? 0 : 10));
        }

        if (limit > 0) {
            TextView off = Ui.button(a, offTomorrow ? "Ipak ne isključuj" : "Isključi od sutra", false);
            off.setOnClickListener(v -> {
                if (offTomorrow) {
                    store.dayLimits.keepDayLimit();
                    // A turn-off whose time came while the sheet was open is already applied.
                    Ui.toast(a, store.dayLimits.baseDayLimit() > 0 ? "Limit ostaje uključen." : "Limit je već isključen.");
                } else {
                    if (!store.dayLimits.turnOffDayLimitTomorrow()) {
                        Ui.toast(a, "Popuštanje pravila može da se zatraži samo od 06:00 do 10:00, a važi sutra u 06:00.");
                        return;
                    }
                    Ui.toast(a, "Isključuje se sutra u 06:00. Danas ostaje "
                            + DayLimit.label(limit).toLowerCase(Locale.ROOT) + ".");
                }
                sheet.dismiss();
                refresh.run();
            });
            box.addView(off, Ui.fill(a, 18));
        }
        sheet.show();
    }

    /** Confirmation before a limit change that can't be undone; then refreshes the home screen. */
    private void confirm(String title, String message, String yes, Runnable onYes) {
        new Sheet(a, title).message(message)
                .secondary("Otkaži", null)
                .primary(yes, () -> {
                    onYes.run();
                    refresh.run();
                    return true;
                })
                .show();
    }

    /** Protection against turning Čuvar off: on applies at once,
     *  off is requested 06–10 and applies tomorrow at 06:00. */
    public void chooseProtect() {
        boolean on = store.protectSelf();
        Sheet sheet = new Sheet(a, "Zaštita od isključivanja").message("Dok je uključena, Čuvar zatvara ekrane telefona "
                + "na kojima bi mogao da se isključi u Pristupačnosti, zaustavi, obriše mu se podaci ili da se deinstalira. "
                + "Ažuriranje Čuvara i dalje radi.\n\n"
                + (on ? "Isključivanje se traži samo od 06:00 do 10:00 i važi sutra u 06:00, pa tek tada Čuvar može da se ukloni."
                      : "Uključivanje važi odmah. Isključivanje se traži samo od 06:00 do 10:00 i važi sutra u 06:00."))
                .secondary("Zatvori", null);
        sheet.primary(on ? "Zatraži isključivanje" : "Uključi", () -> {
            if (!store.setProtectSelf(!on)) {
                Ui.toast(a, "Popuštanje pravila može da se zatraži samo od 06:00 do 10:00, a važi sutra u 06:00.");
                return false;
            }
            refresh.run();
            return true;
        });
        sheet.show();
    }

    /** On-phone measuring: CPU of all of Čuvar, memory and screen checks since the service started. */
    public void showLoad() {
        long now = android.os.SystemClock.elapsedRealtime();
        long procUp = now - android.os.Process.getStartElapsedRealtime();
        long cpu = android.os.Process.getElapsedCpuTime();
        Runtime rt = Runtime.getRuntime();
        long mb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        StringBuilder sb = new StringBuilder();
        sb.append("Procesor: ").append(one(LoadMeter.percent(cpu, procUp))).append(" % vremena otkako Čuvar radi (")
                .append(Ui.fmt(procUp)).append(").\n");
        sb.append("Memorija: ").append(mb).append(" MB.\n\n");
        if (GuardService.running) {
            LoadMeter.Snapshot s = LoadMeter.GUARD.snapshot(now);
            sb.append("Provera ekrana: ").append(s.checks).append(", ").append(one(s.perMinute())).append(" u minutu.\n");
            sb.append("Jedna provera traje prosečno ").append(one(s.avgMs())).append(" ms, najduže ")
                    .append(one(s.maxMs())).append(" ms.\n");
            sb.append("Događaja Pristupačnosti: ").append(s.events).append(".\n\n");
        } else {
            sb.append("Servis Čuvara sada ne radi.\n\n");
        }
        sb.append("Ispod 1 % procesora Čuvar skoro ne troši bateriju. Brojevi kreću od nule kad se Čuvar ponovo pokrene.").append("\n\n");
        List<ErrorLog.Entry> errors = GuardDiagnostics.entries();
        appendErrors(sb, errors);
        Sheet sheet = new Sheet(a, "Opterećenje telefona")
                .message(sb.toString())
                .secondary("Zatvori", null)
                .primary("Osveži", () -> {
                    showLoad();
                    return true;
                });
        if (!errors.isEmpty()) {
            sheet.danger("Obriši greške", () -> {
                GuardDiagnostics.clear();
                showLoad();
                return true;
            });
        }
        sheet.show();
    }

    /** Caught errors: place, type, our class and line, count and last time (no personal data). */
    private static void appendErrors(StringBuilder sb, List<ErrorLog.Entry> errors) {
        if (errors.isEmpty()) {
            sb.append("Uhvaćenih grešaka nema.");
            return;
        }
        int total = 0;
        for (ErrorLog.Entry e : errors) total += e.count;
        sb.append("Zabeležene greške: ").append(total).append('\n');
        Calendar cal = Calendar.getInstance();
        int shown = 0;
        boolean crash = false;
        for (ErrorLog.Entry e : errors) {
            if (e.where.equals("crash")) crash = true;
            if (shown++ >= 8) continue;
            cal.setTimeInMillis(e.last);
            sb.append(Translit.keep(e.where)).append(", ").append(Translit.keep(e.type)).append(", ")
                    .append(Translit.keep(e.frame)).append(" ×").append(e.count)
                    .append(String.format(Locale.US, ", %02d.%02d. %02d:%02d", cal.get(Calendar.DAY_OF_MONTH),
                            cal.get(Calendar.MONTH) + 1, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)))
                    .append('\n');
        }
        sb.append('\n').append(crash ? "„crash“ znači da je Čuvar pao i sam se ponovo pokrenuo. Ostale greške je uhvatio i nastavio da radi."
                : "Čuvar je ove greške uhvatio i nastavio da radi.");
    }

    private static String one(double v) {
        return String.format(Locale.US, "%.1f", v);
    }

    public void showPrivacy() {
        new Sheet(a, "Privatnost")
                .message("Čuvar nema dozvolu za internet i ne šalje nikakve podatke sa telefona. Nema naloga, reklama ni analitike.\n\n"
                        + "Preko Pristupačnosti dobija naziv otvorene aplikacije i sajta u pregledaču, a kod ugrađenih pregledača proverava ograničen deo ekrana. Iz toga pamti samo "
                        + "koliko si vremena proveo u kojoj aplikaciji i na kom sajtu, za poslednjih 14 dana, i tvoja pravila.\n\n"
                        + "Sve je sačuvano samo u memoriji Čuvara na ovom telefonu, ne ulazi u rezervnu kopiju i briše se kad obrišeš aplikaciju.")
                .secondary("Zatvori", null)
                .show();
    }
}
