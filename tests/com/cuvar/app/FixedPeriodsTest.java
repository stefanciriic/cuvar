package com.cuvar.app;

import com.cuvar.app.rules.CodeRegimeMigration;
import com.cuvar.app.rules.DailySchedule;
import com.cuvar.app.rules.FixedPeriods;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Fixed modes: period and days, one-time takeover of existing modes, renaming. */
public final class FixedPeriodsTest {
    private static final String WORK = FixedPeriods.WORK_NAME, NIGHT = FixedPeriods.NIGHT_NAME;
    private static int checks;

    public static void main(String[] args) {
        // apply: only the period and days of the two fixed modes.
        DailySchedule.Rule work = rule(WORK, false, 8, 16);
        work.apps.add("a.b");
        work.sites.add("x.com");
        DailySchedule.Rule night = rule(NIGHT, true, 22, 6);
        night.days = 1;
        DailySchedule.Rule own = rule("Spavanje", true, 23, 7);
        List<DailySchedule.Rule> all = list(work, night, own);
        check(FixedPeriods.apply(all), "changed");
        period(work, 9, 17, DailySchedule.WORK_DAYS);
        period(night, 22, 8, DailySchedule.ALL_DAYS);
        period(own, 23, 7, DailySchedule.ALL_DAYS);
        check(work.enabled && night.enabled, "always on");
        DailySchedule.Rule ownOff = rule("Posao", false, 8, 16);
        check(!FixedPeriods.apply(list(ownOff)) && !ownOff.enabled, "an ordinary mode stays off");
        work.enabled = false;
        check(FixedPeriods.apply(all) && work.enabled, "only turned off: turned on again");
        check(work.apps.contains("a.b") && work.sites.contains("x.com"), "apps and sites stay");
        check(!FixedPeriods.apply(all), "second time nothing changes");
        // The old work hours (every day) become weekdays only.
        work.days = DailySchedule.ALL_DAYS;
        check(FixedPeriods.apply(all) && !work.hasDay(5) && work.hasDay(4), "no weekend");

        // create
        DailySchedule.Rule made = FixedPeriods.create("id", NIGHT);
        period(made, 22, 8, DailySchedule.ALL_DAYS);
        check(made.enabled && made.name.equals(NIGHT) && made.id.equals("id"), "new night mode");
        period(FixedPeriods.create("w", WORK), 9, 17, DailySchedule.WORK_DAYS);

        // adopt by name: case, diacritics and spaces don't matter, and it goes before the period.
        DailySchedule.Rule typed = rule(" nocno  Zakljucavanje", true, 23, 6);
        DailySchedule.Rule same = rule("Spavanje", true, 22, 8);
        check(FixedPeriods.adopt(list(same, typed)), "adopted by name");
        name(typed, NIGHT);
        name(same, "Spavanje");

        // adopt by the exact period, an enabled one first.
        DailySchedule.Rule off = rule("Posao 1", false, 9, 17), on = rule("Posao 2", true, 9, 17);
        DailySchedule.Rule near = rule("Posao 3", true, 9, 18);
        check(FixedPeriods.adopt(list(near, off, on)), "adopted by period");
        name(on, WORK);
        name(off, "Posao 1");
        name(near, "Posao 3");
        DailySchedule.Rule only = rule("Režim 1", false, 22, 8);
        check(!FixedPeriods.adopt(list(only)), "a disabled one is not taken by period");
        name(only, "Režim 1");
        DailySchedule.Rule offName = rule("radno vreme", false, 8, 16);
        check(FixedPeriods.adopt(list(offName)), "a disabled one is taken by name");
        name(offName, WORK);

        // The same period, but not on all the fixed days: stays the user's own mode.
        DailySchedule.Rule sat = rule("Subota", true, 9, 17), sunday = rule("Nedelja", true, 22, 8);
        sat.days = 1 << 5;
        sunday.days = 1 << 6;
        check(!FixedPeriods.adopt(list(sat, sunday)), "days not covered");
        name(sat, "Subota");
        name(sunday, "Nedelja");
        DailySchedule.Rule weekdays = rule("Kancelarija", true, 9, 17);
        weekdays.days = DailySchedule.WORK_DAYS;
        check(FixedPeriods.adopt(list(sat, weekdays)), "days covered");
        name(weekdays, WORK);
        name(sat, "Subota");
        // By name the days don't matter.
        DailySchedule.Rule named = rule("radno vreme", true, 9, 17);
        named.days = 1 << 5;
        check(FixedPeriods.adopt(list(named)), "by name with other days");
        name(named, WORK);

        // The exact name exists: nothing is taken over.
        DailySchedule.Rule extra = rule("Posao", true, 9, 17), similar = rule("radno vreme", true, 9, 17);
        check(!FixedPeriods.adopt(list(extra, similar, rule(WORK, false, 9, 17))), "no takeover");
        name(extra, "Posao");
        name(similar, "radno vreme");

        // A mode with the other reserved name is never taken by its period.
        DailySchedule.Rule swapped = rule(NIGHT, true, 9, 17);
        check(!FixedPeriods.adopt(list(swapped)), "other reserved name");
        DailySchedule.Rule swappedTyped = rule("nocno zakljucavanje", true, 9, 17);
        check(FixedPeriods.adopt(list(swappedTyped)), "similar to the other one");
        name(swappedTyped, NIGHT);
        check(!FixedPeriods.adopt(new ArrayList<>()), "no modes");

        // Several with the same reserved name: enabled first, then the most items; the others get a number.
        DailySchedule.Rule d1 = rule(WORK, false, 8, 16), d2 = rule(WORK, true, 10, 18), d3 = rule(WORK, true, 9, 17);
        DailySchedule.Rule two = rule("Radno vreme 2", true, 7, 8);
        d1.apps.addAll(Arrays.asList("a", "b", "c"));
        d2.sites.add("x.com");
        d3.apps.addAll(Arrays.asList("a", "b"));
        List<DailySchedule.Rule> many = list(d1, two, d2, d3);
        check(FixedPeriods.adopt(many), "duplicates");
        FixedPeriods.apply(many);
        name(d3, WORK);
        name(two, "Radno vreme 2");
        name(d1, "Radno vreme 3");
        name(d2, "Radno vreme 4");
        check(!d1.enabled && d1.start == 8 * 60 && d1.apps.size() == 3, "an ordinary mode, unchanged");
        period(d2, 10, 18, DailySchedule.ALL_DAYS);
        check(!FixedPeriods.adopt(many) && !FixedPeriods.apply(many), "stable");
        check(!FixedPeriods.fixed("Radno vreme 2"), "a numbered one is ordinary");

        // Order as in Store: the code migration first, so a disabled mode with a code locks nothing all day.
        DailySchedule.Rule coded = rule(WORK, false, 9, 17);
        coded.code = true;
        coded.apps.add("com.game");
        coded.sites.add("x.com");
        CodeRegimeMigration.Result m = CodeRegimeMigration.migrate(list(coded), Collections.emptySet(),
                Collections.emptyList(), pkg -> Collections.emptyList());
        FixedPeriods.apply(list(coded));
        check(m.lockApps.isEmpty() && m.blockSites.isEmpty() && coded.enabled && !coded.code, "code migration first");

        // rename
        eq(FixedPeriods.rename(WORK, "Posao"), WORK, "fixed keeps its name");
        eq(FixedPeriods.rename("Posao", "Kancelarija"), "Kancelarija", "ordinary rename");
        eq(FixedPeriods.rename("Posao", WORK), "Posao", "reserved name");
        eq(FixedPeriods.rename("Posao", "nocno zakljucavanje"), "Posao", "similar to a reserved name");
        check(FixedPeriods.refused("Posao", NIGHT) && !FixedPeriods.refused("Posao", "Noć"), "refused");
        check(!FixedPeriods.refused("radno vreme", "radno vreme"), "an unchanged name passes");
        check(FixedPeriods.fixed(WORK) && FixedPeriods.fixed(NIGHT) && !FixedPeriods.fixed("radno vreme"), "fixed");
        System.out.println("FixedPeriodsTest OK (" + checks + ")");
    }

    private static DailySchedule.Rule rule(String name, boolean enabled, int from, int to) {
        return new DailySchedule.Rule(name, name, enabled, from * 60, to * 60);
    }

    private static List<DailySchedule.Rule> list(DailySchedule.Rule... rules) {
        return new ArrayList<>(Arrays.asList(rules));
    }

    private static void period(DailySchedule.Rule r, int from, int to, int days) {
        check(r.start == from * 60 && r.end == to * 60 && r.days == days, r.name + ": " + r.label() + " " + r.daysLabel());
    }

    private static void name(DailySchedule.Rule r, String want) {
        eq(r.name, want, "name");
    }

    private static void eq(String got, String want, String what) {
        check(want.equals(got), what + ": " + got);
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
