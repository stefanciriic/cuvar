package com.cuvar.app.unlock;

import java.util.Random;

/** Humorous messages on the block screen and on an unlock attempt. */
public final class Jokes {

    private static final Random RANDOM = new Random();

    /** The daily limit of an app or site has run out. */
    public static final String[] TIME_UP = {
            "Telefon kaže: dosta je bilo. A telefon je pametan.",
            "Ovo nije kraj sveta. Samo kraj skrolovanja za danas.",
            "Algoritam će preživeti bez tebe do sutra. Obećavamo.",
            "Tvoj palac je tražio slobodan dan. Odobreno.",
            "Napolju postoji nešto što se zove sunce. Ima odlične recenzije.",
            "Čestitamo! Otključao si dostignuće: dnevni limit.",
            "Sutra je novi dan i novi limit. Danas je samo… danas.",
            "Ako ti je dosadno, to je odlično. Tako su nastale sve dobre ideje.",
    };

    /** A site that is always blocked. */
    public static final String[] SITE = {
            "Ništa lično, samo si ga ti stavio na listu.",
            "Ovde nema ničega za tebe. Bukvalno, blokirali smo ga.",
            "Znaš ti dobro zašto je ovaj sajt na listi.",
            "Ovaj sajt je trenutno na odmoru. Od tebe.",
    };

    /** An app locked with the PIN. */
    public static final String[] LOCK = {
            "Kuc, kuc. Ko je? Šifra, ali tek u pet.",
            "Ova aplikacija je pod ključem. Ti imaš ključ. Valjda.",
            "Samo da proverimo da si to stvarno ti.",
    };

    /** An active time mode. */
    public static final String[] SCHEDULE = {
            "Prošli ti je rekao da je ovo loša ideja u ovo doba.",
            "Režim radi tačno ono što si mu rekao. Ne ljuti se na njega.",
            "Ovo je trenutak kad spuštaš telefon i postaješ legenda.",
            "Telefon ima radno vreme. Sad je pauza.",
    };

    /** The question before entering the PIN on the block screen. */
    public static final String[] ARE_YOU_SURE = {
            "Malopre si bio odlučan da ovo blokiraš. Šta se promenilo?",
            "Ovo je trenutak kad ćeš sutra reći: zašto sam otključao?",
            "Tvoje buduće ja te gleda. Razočarano.",
            "Samo da proverim: ovo je hitno ili ti je samo dosadno?",
            "Možeš da otključaš. Ali možeš i da budeš heroj.",
            "Pet minuta, kažeš? Svi znamo kako se to završava.",
    };

    public static final String[] YES = {
            "Da, znam šta radim",
            "Da, hitno je",
            "Otključaj, molim te",
    };

    public static final String[] NO = {
            "Ne, u pravu si",
            "Dobro, pobedio si",
            "Idem da radim nešto korisno",
    };

    private Jokes() {
    }

    public static String pick(String[] options) {
        return options[RANDOM.nextInt(options.length)];
    }
}
