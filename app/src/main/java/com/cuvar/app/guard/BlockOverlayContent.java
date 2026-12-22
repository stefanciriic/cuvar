package com.cuvar.app.guard;

import com.cuvar.app.rules.ItemKey;
import com.cuvar.app.GuardService;
import com.cuvar.app.data.Unlocks;
import com.cuvar.app.rules.DailyCode;
import com.cuvar.app.rules.DailySchedule;
import com.cuvar.app.rules.DayLimit;
import com.cuvar.app.rules.UnlockCost;
import com.cuvar.app.ui.Safe;
import com.cuvar.app.ui.Ui;
import com.cuvar.app.unlock.ChallengePick;
import com.cuvar.app.unlock.Jokes;
import com.cuvar.app.unlock.NumberGameView;
import com.cuvar.app.unlock.QuickGame;
import com.cuvar.app.unlock.QuickGameView;
import com.cuvar.app.unlock.PinPad;
import com.cuvar.app.unlock.Quiz;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.graphics.Typeface;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Random;

/** Builds the guarded app and site lock screen and its unlock interactions. */
public final class BlockOverlayContent {
    private static final Random RANDOM = new Random();
    /** Last challenge choice, so a random pick does not repeat it (after a process restart it can). */
    private static String lastPick;
    private final GuardService host;

    public BlockOverlayContent(GuardService host) {
        this.host = host;
    }

    /** Builds the lock screen and wires its existing unlock and exit actions. */
    public View build(String key, int kind, DailySchedule.Rule rule, boolean cooling, boolean code) {
        if (kind == GuardService.KIND_PAUSE) return host.pauseOverlayContent.build(key);
        final Context c = host;
        final boolean isSite = ItemKey.isSite(key);
        String name = isSite ? ItemKey.name(key) : host.appLabel(ItemKey.name(key));

        String title;
        String sub;
        String joke;
        if (kind == GuardService.KIND_NIGHT) {
            title = "Noćna blokada";
            sub = "Od " + DailyCode.LOCK_HOUR + ":00 do 0" + DailyCode.NIGHT_END_HOUR + ":00 sve iz tvojih pravila je zaključano. "
                    + name + " se ne otvara do jutra, ni šifrom.";
            joke = Jokes.pick(Jokes.SCHEDULE);
        } else if (kind == GuardService.KIND_DAY) {
            title = "Dnevni limit je potrošen";
            sub = "Danas si u aplikacijama i na sajtovima iz svojih pravila proveo "
                    + Ui.fmt(host.store.dayLimits.guardedToday()) + ", a limit je " + DayLimit.label(host.store.dayLimits.dayLimit()) + ". " + name
                    + " je zaključan do ponoći i ne može da se otključa, ni šifrom.";
            joke = Jokes.pick(Jokes.TIME_UP);
        } else if (kind == GuardService.KIND_OPENS) {
            String pkg = ItemKey.name(key);
            title = "Otvaranja za danas su potrošena";
            sub = name + " si danas otvorio " + Ui.count(host.store.usageLog.opensToday(key), "put", "puta", "puta") + ", a dozvoljeno je "
                    + host.store.appOpensNow(pkg) + ". Do ponoći se ne otvara, ni šifrom.";
            joke = Jokes.pick(Jokes.TIME_UP);
        } else if (kind == GuardService.KIND_BREAK) {
            String pkg = ItemKey.name(key);
            long left = host.store.sessions.sessionBreakLeft(pkg);
            title = "Vreme je za pauzu";
            sub = "Bio si u " + name + " " + host.store.appSessionNow(pkg) + " min u komadu. "
                    + name + " se ponovo otvara posle pauze, za " + Ui.fmt(left) + ", ni šifrom ranije.";
            joke = Jokes.pick(Jokes.TIME_UP);
        } else if (kind == GuardService.KIND_FOCUS) {
            title = "Fokus režim je aktivan";
            long left = host.store.focus.focusLeft();
            sub = "Dozvoljene su samo aplikacije i sajtovi koje si izabrao. Fokus traje još "
                    + Ui.fmt(left) + " i ne može se zaobići dnevnom šifrom.";
            joke = Jokes.pick(Jokes.SCHEDULE);
        } else if (kind == GuardService.KIND_SCHEDULE && rule != null) {
            title = "Režim „" + rule.name + "“ je aktivan";
            sub = name + " je blokiran " + rule.daysLabel() + ", od " + DailySchedule.label(rule.start)
                    + " do " + DailySchedule.label(rule.end) + ".";
            joke = Jokes.pick(Jokes.SCHEDULE);
        } else if (kind == GuardService.KIND_BROWSER) {
            title = name + " je zaključan";
            sub = "U ovom pregledaču Čuvar ne vidi koji je sajt otvoren, pa je zaključan dok imaš pravila za sajtove ili za pregledač. "
                    + "Koristi Chrome, Samsung Internet, Firefox, Edge, Brave ili Vivaldi. Otvara se dnevnom šifrom, od "
                    + DailyCode.CHANGE_HOUR + ":00 do " + DailyCode.LOCK_HOUR + ":00.";
            joke = Jokes.pick(Jokes.LOCK);
        } else if (kind == GuardService.KIND_CLONER) {
            title = name + " je zaključan";
            sub = "U aplikaciji za kloniranje bi se zaključane aplikacije otvarale pod drugim imenom. "
                    + "Zato je zaključana dok imaš pravila za aplikacije. Otvara se dnevnom šifrom, od "
                    + DailyCode.CHANGE_HOUR + ":00 do " + DailyCode.LOCK_HOUR + ":00.";
            joke = Jokes.pick(Jokes.LOCK);
        } else if (kind == GuardService.KIND_INAPP) {
            title = "Link je zaključan";
            sub = "U pregledaču unutar aplikacije " + name + " Čuvar ne vidi koji je sajt otvoren, a imaš pravila za sajtove. "
                    + "Vrati se nazad ili otvori link u Chrome-u (meni sa tri tačke, „Otvori u pregledaču“). "
                    + "Otvara se i dnevnom šifrom, od " + DailyCode.CHANGE_HOUR + ":00 do " + DailyCode.LOCK_HOUR + ":00.";
            joke = Jokes.pick(Jokes.SITE);
        } else if (kind == GuardService.KIND_ADDRESS) {
            title = "Adresa sajta nije dostupna";
            sub = "Čuvar još nije mogao da pročita adresu u " + name + ", a imaš pravila za sajtove. "
                    + "Vrati se nazad i prikaži adresnu traku ili otvori sajt u drugom podržanom pregledaču. "
                    + "Otključavanje dnevnom šifrom važi kao i za pregledač bez dostupne adrese.";
            joke = Jokes.pick(Jokes.SITE);
        } else if (kind == GuardService.KIND_UNSEEN_SITE) {
            title = name + " je zaključan";
            sub = "Ovde Čuvar ne vidi koji je sajt otvoren, a neki sajt je sada blokiran bez otključavanja "
                    + "(vremenski režim ili potrošen dnevni limit sajta). Zato se ni dnevnom šifrom ne otvara dok to traje. "
                    + "Koristi Chrome, Samsung Internet, Firefox, Edge, Brave ili Vivaldi.";
            joke = Jokes.pick(Jokes.SITE);
        } else if (kind == GuardService.KIND_LOCK) {
            title = name + " je zaključan";
            sub = "Otvara se dnevnom šifrom, od " + DailyCode.CHANGE_HOUR + ":00 do " + DailyCode.LOCK_HOUR + ":00. Šifra se vidi u Čuvaru.";
            joke = Jokes.pick(Jokes.LOCK);
        } else if (kind == GuardService.KIND_SITE) {
            title = "Sajt je blokiran";
            sub = name + " je na tvojoj listi blokiranih sajtova. Otvara se dnevnom šifrom, od "
                    + DailyCode.CHANGE_HOUR + ":00 do " + DailyCode.LOCK_HOUR + ":00.";
            joke = Jokes.pick(Jokes.SITE);
        } else {
            title = "Vreme je isteklo";
            long used = host.store.usedShared(isSite ? key : ItemKey.name(key));
            sub = "Danas si na " + name + " proveo " + Ui.fmt(used) + ". Dnevni limit je potrošen i "
                    + name + " je zaključan do ponoći, ni šifrom se ne otvara.";
            joke = Jokes.pick(Jokes.TIME_UP);
        }

        ScrollView scroll = new ScrollView(c);
        scroll.setBackgroundColor(Ui.NIGHT);
        scroll.setFillViewport(true);
        scroll.setClickable(true);

        LinearLayout box = Ui.column(c);
        box.setGravity(Gravity.CENTER);
        int p = Ui.dp(c, 24);
        box.setPadding(p, p, p, p);

        TextView eyebrow = Ui.text(c, "ČUVAR", 12, Ui.NIGHT_ACCENT, true);
        eyebrow.setLetterSpacing(0.25f);
        eyebrow.setGravity(Gravity.CENTER);
        box.addView(eyebrow, Ui.fill(c, 0));

        TextView t = Ui.text(c, title, 25, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        box.addView(t, Ui.fill(c, 10));

        TextView s = Ui.text(c, sub, 15, Ui.NIGHT_MUTED, false);
        s.setGravity(Gravity.CENTER);
        box.addView(s, Ui.fill(c, 8));

        int tries = host.store.usageLog.opensToday("try:" + key);
        if (tries > 1) {
            TextView tr = Ui.text(c, "Ovo ti je danas " + tries + ". pokušaj.", 15, 0xFFFFFFFF, true);
            tr.setGravity(Gravity.CENTER);
            box.addView(tr, Ui.fill(c, 10));
        }

        TextView j = Ui.text(c, joke, 16, Ui.NIGHT_ACCENT, false);
        j.setGravity(Gravity.CENTER);
        j.setTypeface(Typeface.create("sans-serif", Typeface.ITALIC));
        box.addView(j, Ui.fill(c, 16));

        // The biggest button on screen is the exit: the easiest choice is to give up.
        TextView close = overlayButton(c, host.screen.splitExit ? "Izađi iz podeljenog ekrana" : "Zatvori");
        close.setTextSize(17);
        close.setBackground(Ui.pressable(Ui.ACCENT, Ui.ACCENT_DOWN, Ui.dp(c, 14)));
        final int k = kind;
        close.setOnClickListener(Safe.click("overlayClose", v -> host.screen.leaveBlock(key, k)));
        box.addView(close, Ui.fill(c, 20));

        if (cooling) {
            // Pause after unlocking: no button and no PIN, just a countdown.
            host.screen.cooldownLabel = Ui.text(c, BlockScreen.cooldownText(host.store.unlock.cooldownLeft(key)), 15, 0xFFFFFFFF, true);
            host.screen.cooldownLabel.setGravity(Gravity.CENTER);
            box.addView(host.screen.cooldownLabel, Ui.fill(c, 22));
            if (host.store.unlock.emergencyAvailable() && host.store.unlock.dailyCodeVisible()) {
                final LinearLayout urgent = Ui.column(c);
                urgent.setGravity(Gravity.CENTER_HORIZONTAL);
                box.addView(urgent, Ui.fill(c, 16));
                TextView ask = overlayButton(c, "Hitno otključavanje (" + Unlocks.EMERGENCY_MS / 60000L + " min)");
                ask.setTextColor(Ui.NIGHT_MUTED);
                ask.setBackground(null);
                ask.setOnClickListener(Safe.click("overlayAsk", v -> showChallenge(urgent, () -> showEmergencyPad(urgent, key, code), null)));
                urgent.addView(ask);
            }
        } else if (code && !GuardService.hard(kind) && !host.store.unlock.dailyCodeVisible()) {
            // The code does not work outside 17–22, so there is no point playing a game or answering questions.
            TextView later = Ui.text(c, "Otključavanje je moguće samo od " + DailyCode.CHANGE_HOUR + ":00 do "
                    + DailyCode.LOCK_HOUR + ":00, uz igricu ili pitanja i dnevnu šifru.", 14, Ui.NIGHT_MUTED, false);
            later.setGravity(Gravity.CENTER);
            box.addView(later, Ui.fill(c, 22));
        } else if (code && !GuardService.hard(kind) && UnlockCost.next(host.store.unlock.unlocksToday()) == null) {
            // Each unlock in a day costs more, and after the last one there are none until tomorrow.
            TextView spent = Ui.text(c, "Danas si već otključao " + UnlockCost.MAX
                    + " puta. Sledeće otključavanje je moguće sutra od " + DailyCode.CHANGE_HOUR + ":00.", 14, Ui.NIGHT_MUTED, false);
            spent.setGravity(Gravity.CENTER);
            box.addView(spent, Ui.fill(c, 22));
        } else if (code && !GuardService.hard(kind)) {
            final LinearLayout unlock = Ui.column(c);
            unlock.setGravity(Gravity.CENTER_HORIZONTAL);
            box.addView(unlock, Ui.fill(c, 22));
            // A locked app asks for an answer then the PIN at once; for used-up time or a blocked site we ask first.
            if (kind == GuardService.KIND_LOCK || kind == GuardService.KIND_BROWSER || kind == GuardService.KIND_CLONER) {
                showChallenge(unlock, () -> showPinPad(unlock, key, code), null);
            } else {
                TextView ask = overlayButton(c, "Ipak želim da otključam");
                ask.setTextColor(Ui.NIGHT_MUTED);
                ask.setBackground(null);
                ask.setOnClickListener(Safe.click("overlayAsk", v -> showAreYouSure(unlock, key, k, code)));
                unlock.addView(ask);
            }
        }

        LinearLayout actions = Ui.row(c);
        actions.setGravity(Gravity.CENTER);
        // A blocked site in the browser has already been sent back (BlockScreen), so it only has „Zatvori“.
        if ((isSite || kind == GuardService.KIND_INAPP || kind == GuardService.KIND_ADDRESS
                || kind == GuardService.KIND_UNSEEN_SITE) && !host.screen.sitePage(key, kind)) {
            TextView back = overlayButton(c, "Nazad");
            back.setOnClickListener(Safe.click("overlayBack", v -> {
                if ((ItemKey.isSite(key) || k == GuardService.KIND_ADDRESS || k == GuardService.KIND_UNSEEN_SITE)
                        && host.screen.browserForCurrentBlock() != null) {
                    host.screen.leaveBlock(key, k);
                } else {
                    host.screen.overlayGlobalBack();
                    host.h.removeCallbacks(host.recheckSoon);
                    host.h.postDelayed(host.recheckSoon, 600);
                }
            }));
            actions.addView(back, actionParams(c));
        }
        if (actions.getChildCount() > 0) box.addView(actions, Ui.fill(c, 12));

        scroll.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    /** A playful „Jesi li siguran?“ before entering the PIN. */
    private void showAreYouSure(final LinearLayout area, final String key, final int kind, final boolean code) {
        final Context c = host;
        area.removeAllViews();
        TextView q = Ui.text(c, "Jesi li siguran?", 22, 0xFFFFFFFF, true);
        q.setGravity(Gravity.CENTER);
        area.addView(q, Ui.fill(c, 0));
        TextView why = Ui.text(c, Jokes.pick(Jokes.ARE_YOU_SURE), 15, Ui.NIGHT_MUTED, false);
        why.setGravity(Gravity.CENTER);
        area.addView(why, Ui.fill(c, 6));
        area.addView(rulesNote(c), Ui.fill(c, 8));

        TextView no = overlayButton(c, Jokes.pick(Jokes.NO));
        no.setBackground(Ui.pressable(Ui.ACCENT, Ui.ACCENT_DOWN, Ui.dp(c, 14)));
        no.setOnClickListener(Safe.click("overlayNo", v -> host.screen.leaveBlock(key, kind)));
        area.addView(no, Ui.fill(c, 16));

        TextView yes = overlayButton(c, Jokes.pick(Jokes.YES));
        yes.setOnClickListener(Safe.click("overlayYes", v -> showChallenge(area, () -> showPinPad(area, key, code), null)));
        area.addView(yes, Ui.fill(c, 10));
    }

    /** After an answer: enough correct in a row moves on, else a new question (a mistake adds one, max 3). */
    private void answer(LinearLayout area, Runnable onPass, boolean ok) {
        if (ok) {
            if (Quiz.LADDER.correct()) {
                onPass.run();
            } else {
                showQuiz(area, onPass, "Tačno!");
            }
        } else {
            Quiz.LADDER.wrong();
            int need = Quiz.LADDER.required();
            showQuiz(area, onPass, "Netačno. Sada treba " + need + " tačna odgovora zaredom.");
        }
    }

    /**
     * A new attempt (opening the screen or losing a game): picks a challenge via ChallengePick, when random
     * a different one from last time. Quizzes on a new attempt start from the ladder for today's unlock.
     */
    private void showChallenge(final LinearLayout area, final Runnable onPass, String notice) {
        int done = host.store.unlock.unlocksToday();
        UnlockCost cost = UnlockCost.emergency(done);
        String ch = Ui.unlockChallenge(host);
        String pick = ChallengePick.pick(ch, Ui.GAMES, lastPick, RANDOM);
        lastPick = pick;
        // With random choice, losing a game gives a new challenge; a chosen game starts over.
        final boolean random = Ui.CHALLENGE_GAMES.equals(ch) || Ui.CHALLENGE_MIX.equals(ch);
        NumberGameView.Lost lost = !random ? null : late -> showChallenge(area, onPass,
                late ? "Vreme je isteklo. Probaj nešto drugo." : "Pogrešno. Probaj nešto drugo.");
        if (Ui.CHALLENGE_NUMBERS.equals(pick)) {
            String price = done == 0 ? null : (done + 1) + ". otključavanje danas: brojevi do " + cost.side * cost.side
                    + " za " + cost.timeMs / 1000 + " s";
            NumberGameView.show(host, host.h, area, onPass, notice != null ? notice : price, cost.side, cost.timeMs, lost);
            return;
        }
        QuickGame.Kind quick = QuickGameView.kind(pick);
        if (quick != null) {
            // The level follows the number of unlocks today (cost.answers is 1, 2 or 3).
            int level = cost.answers - 1;
            String price = done == 0 ? null : (done + 1) + ". otključavanje danas: "
                    + Ui.count(QuickGame.rounds(quick, level), "zadatak", "zadatka", "zadataka")
                    + " za " + QuickGame.timeMs(quick, level) / 1000 + " s";
            QuickGameView.show(host, host.h, area, onPass, notice != null ? notice : price, quick, level, lost);
            return;
        }
        Quiz.LADDER.atLeast(cost.answers);
        showQuiz(area, onPass, notice);
    }

    /** A question before the code. A correct answer moves on, a wrong one requires more correct in a row. */
    private void showQuiz(final LinearLayout area, final Runnable onPass, String notice) {
        final Context c = host;
        area.removeAllViews();
        final Quiz.Question q = Quiz.next();

        int need = Quiz.LADDER.required(), left = Quiz.LADDER.left();
        String title = need == 1 ? "Prvo odgovori na pitanje"
                : left == need ? "Treba " + need + " tačna odgovora zaredom"
                : "Još " + Ui.count(left, "tačan odgovor", "tačna odgovora", "tačnih odgovora") + " zaredom";
        TextView head = Ui.text(c, title, 20, 0xFFFFFFFF, true);
        head.setGravity(Gravity.CENTER);
        area.addView(head, Ui.fill(c, 0));
        if (notice != null) {
            TextView n = Ui.text(c, notice, 14, Ui.NIGHT_ACCENT, false);
            n.setGravity(Gravity.CENTER);
            area.addView(n, Ui.fill(c, 8));
        }
        TextView cat = Ui.caps(c, q.category, 11, Ui.NIGHT_MUTED);
        cat.setGravity(Gravity.CENTER);
        area.addView(cat, Ui.fill(c, 16));
        TextView text = Ui.text(c, q.text, 18, 0xFFFFFFFF, false);
        text.setGravity(Gravity.CENTER);
        area.addView(text, Ui.fill(c, 6));

        if (q.typed()) {
            final PinPad pad = new PinPad(c, true);
            pad.showDigits();
            pad.setListener(given -> answer(area, onPass, q.isCorrect(given)));
            area.addView(pad, Ui.fill(c, 12));
        } else {
            for (final String choice : q.choices) {
                TextView b = overlayButton(c, choice);
                b.setOnClickListener(Safe.click("overlayAnswer", v -> answer(area, onPass, q.isCorrect(choice))));
                area.addView(b, Ui.fill(c, 10));
            }
        }
    }

    /** Keypad for the daily code. */
    private void showPinPad(final LinearLayout area, final String key, final boolean code) {
        area.removeAllViews();
        if (code) area.addView(codeNote(host), Ui.fill(host, 0));
        area.addView(rulesNote(host), Ui.fill(host, code ? 6 : 0));
        final PinPad pad = new PinPad(host, true);
        pad.setListener(pin -> {
            if (host.store.unlock.cooldownLeft(key) > 0) {
                host.safeCheck(); // the pause started while the keypad was open
                return;
            }
            String err = host.store.unlock.tryCode(pin);
            if (err == null) {
                host.store.unlock.startUnlock(key);
                // Remove the screen at once: the check below may return early (the window is not being read right now),
                // so the screen would stay though the code was accepted. If another rule still applies, the check restores it.
                host.screen.hideIfShowing(key);
                host.safeCheck();
            } else {
                pad.clear();
                pad.setMessage(err);
            }
        });
        area.addView(pad, Ui.fill(host, 12));
    }

    /** Emergency unlock bypassing the pause: after the questions, a warning then the PIN. */
    private void showEmergencyPad(final LinearLayout area, final String key, final boolean code) {
        final Context c = host;
        area.removeAllViews();
        TextView t = Ui.text(c, "Hitno otključavanje", 20, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        area.addView(t, Ui.fill(c, 0));
        String times = Unlocks.EMERGENCY_PER_DAY == 1 ? "samo jednom dnevno"
                : Unlocks.EMERGENCY_PER_DAY + " puta dnevno";
        TextView note = Ui.text(c, "Otključava na " + Unlocks.EMERGENCY_MS / 60000L
                + " min i može se iskoristiti " + times + ". Ako ga sada potrošiš, do ponoći ga više nemaš.",
                13, Ui.NIGHT_MUTED, false);
        note.setGravity(Gravity.CENTER);
        area.addView(note, Ui.fill(c, 6));
        if (code) area.addView(codeNote(c), Ui.fill(c, 8));
        final PinPad pad = new PinPad(c, true);
        pad.setListener(pin -> {
            if (!host.store.unlock.emergencyAvailable()) {
                pad.clear();
                pad.setMessage("Hitno otključavanje je danas već iskorišćeno");
                return;
            }
            String err = host.store.unlock.tryCode(pin);
            if (err == null) {
                host.store.unlock.startEmergency(key);
                host.screen.hideIfShowing(key);
                host.safeCheck();
            } else {
                pad.clear();
                pad.setMessage(err);
            }
        });
        area.addView(pad, Ui.fill(c, 12));
    }

    private static TextView codeNote(Context c) {
        TextView t = Ui.text(c, "Unesi dnevnu šifru (4 cifre) iz Čuvara.", 15, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** Warning before unlocking: how long it lasts and what follows. */
    private static TextView rulesNote(Context c) {
        TextView t = Ui.text(c, "Otključano je " + Unlocks.UNLOCK_USE_MS / 60000L
                + " min, a posle toga " + Unlocks.UNLOCK_COOLDOWN_MS / 60000L
                + " min nema otključavanja ničega, ni šifrom.", 13, Ui.NIGHT_MUTED, false);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private static TextView overlayButton(Context c, String label) {
        TextView b = Ui.text(c, label, 15, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.pressable(Ui.NIGHT_KEY, Ui.NIGHT_KEY_DOWN, Ui.dp(c, 14)));
        int ph = Ui.dp(c, 22);
        int pv = Ui.dp(c, 13);
        b.setPadding(ph, pv, ph, pv);
        return b;
    }

    private static LinearLayout.LayoutParams actionParams(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        int m = Ui.dp(c, 6);
        lp.setMargins(m, 0, m, 0);
        return lp;
    }
}
