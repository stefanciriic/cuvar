package com.cuvar.app;

import com.cuvar.app.guard.MusicOwner;

/** The block screen doesn't stop music started from another app (Spotify in the background). */
public final class MusicOwnerTest {
    private static int checks;

    public static void main(String[] args) {
        String spotify = "com.spotify.music", home = "launcher", ig = "com.instagram.android";

        // Spotify started from the home screen, then a locked Instagram opened.
        String owner = MusicOwner.next(false, false, true, null, home);
        check(home.equals(owner), "Muzika je krenula dok je napred bio početni ekran");
        check(MusicOwner.belongsToOther(true, owner, ig), "Blokada Instagrama ne zaustavlja Spotify");

        // Instagram used along with Spotify and the limit runs out: the music still isn't Instagram's.
        owner = MusicOwner.next(false, true, true, owner, ig);
        check(home.equals(owner), "Vlasnik ostaje dok muzika svira");
        check(MusicOwner.belongsToOther(true, owner, ig), "Istekao limit uz Spotify: muzika svira dalje");

        // Music stops, then starts while Instagram is in front: that's Instagram's sound.
        owner = MusicOwner.next(false, true, false, owner, ig);
        check(owner == null, "Muzika je stala");
        owner = MusicOwner.next(false, false, true, owner, ig);
        check(ig.equals(owner), "Zvuk je krenuo u Instagramu");
        check(!MusicOwner.belongsToOther(true, owner, ig), "Zvuk zaključane aplikacije se zaustavlja");

        // Čuvar started while music was already playing: unknown whose it is, leave it alone.
        owner = MusicOwner.next(true, false, true, null, ig);
        check(MusicOwner.UNKNOWN.equals(owner), "Nepoznat vlasnik");
        check(MusicOwner.belongsToOther(true, owner, ig), "Nepoznata muzika se ne zaustavlja");

        check(!MusicOwner.belongsToOther(false, spotify, ig), "Ništa ne svira: blokada sme da utiša");
        System.out.println("MusicOwnerTest: " + checks + " checks passed.");
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
