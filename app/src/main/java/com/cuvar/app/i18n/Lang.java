package com.cuvar.app.i18n;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * English or German translation at display time. Čuvar's text is written in Serbian in the code, and
 * translations are in assets/en.tsv and assets/de.tsv: a whole text or part of a sentence (when built
 * from parts and values) and its translation. German is loaded over English, so text without a German
 * line yet stays English. Display first looks up the whole text, then replaces known parts,
 * from longest to shortest.
 */
public final class Lang {

    /** A translation is selected (English or German). Set from the settings (Ui.loadScript). */
    public static volatile boolean translated;
    /** German is selected (date format, language of weekdays). */
    public static volatile boolean german;

    private static volatile Map<String, String> exact = Collections.emptyMap();
    private static volatile List<String> parts = Collections.emptyList();
    // lines where English is the same (" min", "Period: "): they change nothing but mark them as checked
    private static volatile Set<String> same = Collections.emptySet();
    // which language is loaded ("en", "de"), to reload when the language changes
    private static volatile String loadedLang = "";

    private Lang() {
    }

    /** Whether the translation for the language ("en", "de") is loaded. */
    public static boolean loaded(String lang) {
        return lang.equals(loadedLang) && !exact.isEmpty();
    }

    /** Loads "serbian<TAB>translation" lines; # at the start of a line is a comment. */
    public static void load(Reader in) throws IOException {
        load("", in);
    }

    /** Loads tables in order: a line from a later table replaces the same Serbian text (de.tsv over en.tsv). */
    public static void load(String lang, Reader... tables) throws IOException {
        Map<String, String> map = new HashMap<>();
        Set<String> sameRows = new HashSet<>();
        for (Reader in : tables) {
            BufferedReader r = new BufferedReader(in);
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String sr = unescape(line.substring(0, tab));
                String tr = unescape(line.substring(tab + 1));
                if (!sr.equals(tr)) {
                    map.put(sr, tr);
                    sameRows.remove(sr);
                } else {
                    map.remove(sr);
                    sameRows.add(sr);
                }
            }
        }
        List<String> keys = new ArrayList<>();
        for (String k : map.keySet()) if (hasLetter(k)) keys.add(k);
        keys.sort((a, b) -> b.length() - a.length());
        exact = map;
        parts = keys;
        same = sameRows;
        loadedLang = lang;
    }

    /** Whether the text has a line in the loaded table (even when the translation is the same). */
    public static boolean known(String sr) {
        return exact.containsKey(sr) || same.contains(sr);
    }

    public static String get(String sr) {
        String en = exact.get(sr);
        return en == null ? sr : en;
    }

    /** A whole text or text built from parts and values (numbers, app names). */
    public static String translate(String s) {
        if (s == null || s.isEmpty()) return s;
        String whole = exact.get(s);
        if (whole != null) return whole;
        List<Edit> edits = edits(s);
        if (edits.isEmpty()) return s;
        StringBuilder out = new StringBuilder();
        int at = 0;
        for (Edit e : edits) {
            out.append(s, at, e.start).append(e.repl);
            at = e.end;
        }
        return out.append(s, at, s.length()).toString();
    }

    public static final class Edit {
        public final int start, end;
        public final String repl;

        public Edit(int start, int end, String repl) {
            this.start = start;
            this.end = end;
            this.repl = repl;
        }
    }

    /** Replacements in order from the start; parts do not overlap, and a word is replaced only whole. */
    public static List<Edit> edits(String s) {
        List<Edit> out = new ArrayList<>();
        String whole = exact.get(s);
        if (whole != null) {
            out.add(new Edit(0, s.length(), whole));
            return out;
        }
        boolean[] used = new boolean[s.length()];
        for (String k : parts) {
            if (k.length() > s.length()) continue;
            int from = 0;
            while (true) {
                int at = s.indexOf(k, from);
                if (at < 0) break;
                int end = at + k.length();
                from = at + 1;
                if (!wordEdge(s, at, k, end)) continue;
                boolean free = true;
                for (int i = at; i < end; i++) {
                    if (used[i]) {
                        free = false;
                        break;
                    }
                }
                if (!free) continue;
                for (int i = at; i < end; i++) used[i] = true;
                out.add(new Edit(at, end, exact.get(k)));
                from = end;
            }
        }
        out.sort((a, b) -> a.start - b.start);
        return out;
    }

    private static boolean wordEdge(String s, int at, String k, int end) {
        if (Character.isLetter(k.charAt(0)) && at > 0 && Character.isLetter(s.charAt(at - 1))) return false;
        if (Character.isLetter(k.charAt(k.length() - 1)) && end < s.length() && Character.isLetter(s.charAt(end))) return false;
        return true;
    }

    private static boolean hasLetter(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) return true;
        return false;
    }

    /** Same notation as in Java code: \n, \t, \", \\ and \\uXXXX. */
    public static String unescape(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                b.append(c);
                continue;
            }
            char n = s.charAt(++i);
            switch (n) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'u':
                    if (i + 4 < s.length()) {
                        b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                        i += 4;
                    }
                    break;
                default: b.append(n);
            }
        }
        return b.toString();
    }
}
