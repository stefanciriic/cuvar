package com.cuvar.app;

import com.cuvar.app.data.Store;
import com.cuvar.app.ui.Sheet;
import com.cuvar.app.ui.Safe;
import com.cuvar.app.ui.Ui;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Common base for screens with lists. */
public abstract class SubActivity extends Activity {

    protected Store store;
    private boolean dark;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.theme(this);
        dark = Ui.dark;
        super.onCreate(savedInstanceState);
        Safe.screen(this, "subCreate", () -> store = Store.get(this));
        Ui.styleWindow(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Ui.wantsDark(this) != dark) {
            recreate();
            return;
        }
    }

    /** Header with a back arrow, a title and a short explanation. */
    protected LinearLayout header(String title, String sub) {
        return header(title, sub, true);
    }

    protected LinearLayout header(String title, String sub, boolean withBack) {
        LinearLayout box = Ui.column(this);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, withBack ? 20 : 28), Ui.dp(this, 20), Ui.dp(this, 10));
        if (!withBack) {
            box.addView(Ui.text(this, title, 34, Ui.INK, true));
            box.addView(Ui.text(this, sub, 14, Ui.MUTED, false), Ui.fill(this, 2));
            return box;
        }
        TextView back = Ui.text(this, "‹ Nazad", 15, Ui.ACCENT, true);
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setMinHeight(Ui.dp(this, 48));
        back.setContentDescription(Ui.cyr("Nazad"));
        back.setPadding(0, Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        back.setOnClickListener(v -> finish());
        box.addView(back, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        box.addView(Ui.text(this, title, 30, Ui.INK, true), Ui.fill(this, 4));
        box.addView(Ui.text(this, sub, 14, Ui.MUTED, false), Ui.fill(this, 4));
        return box;
    }

    /**
     * During a night block, an app without a rule is locked as soon as it gets a rule; when the total
     * limit is used up, as soon as it gets its own rule (a mode alone does not). A rule is removed
     * only tomorrow, so the user is asked first, so this does not happen by accident.
     * adding: some rule remains (a mode too); ownRule: own rule.
     */
    protected void saveGuarding(String pkg, String label, boolean adding, boolean ownRule, Runnable save) {
        String why = store.dayLimits.lockedOnceGuarded(adding && !store.appGuarded(pkg),
                ownRule && !store.dayLimitApp(pkg) && !store.dayLimitFree(pkg));
        if (why == null) {
            save.run();
            return;
        }
        new Sheet(this, "Zaključaće se odmah")
                .message(why + ". Čim " + label + " dobije pravilo, zaključava se do sutra ujutru, "
                        + "a pravilo može da se skine samo od 06:00 do 10:00, i to važi sutra u 06:00.")
                .secondary("Otkaži", null)
                .primary("Ipak dodaj", () -> {
                    save.run();
                    return true;
                })
                .show();
    }
}
