package com.cuvar.app.unlock;

import java.util.Random;

/**
 * Picks what is solved for the next unlock attempt. For "games" and "mix" never the same as last
 * time; a chosen quiz or specific game stays the same. No Android classes (tests/ChallengePickTest).
 * Values are the same as Ui.CHALLENGE_QUIZ, Ui.CHALLENGE_GAMES and Ui.CHALLENGE_MIX.
 */
public final class ChallengePick {
    public static final String QUIZ = "quiz";
    public static final String GAMES = "games";
    public static final String MIX = "mix";

    private ChallengePick() {
    }

    /** Next challenge: QUIZ or one of the games from games. last is the previous pick (null if none). */
    public static String pick(String challenge, String[] games, String last, Random r) {
        if (GAMES.equals(challenge)) return otherGame(games, last, r);
        if (MIX.equals(challenge)) {
            // After a quiz always a game; otherwise about half and half, but not the same game.
            if (QUIZ.equals(last) || r.nextBoolean()) return otherGame(games, last, r);
            return QUIZ;
        }
        return challenge;
    }

    /** Random game, different from last when the list has more than one. */
    private static String otherGame(String[] games, String last, Random r) {
        if (games.length == 1) return games[0];
        int skip = -1;
        for (int i = 0; i < games.length; i++) if (games[i].equals(last)) skip = i;
        if (skip < 0) return games[r.nextInt(games.length)];
        int i = r.nextInt(games.length - 1);
        return games[i >= skip ? i + 1 : i];
    }
}
