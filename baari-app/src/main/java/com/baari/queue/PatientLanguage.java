package com.baari.queue;

import java.util.Locale;

/** The languages patients can be addressed in: the ones with a {@code messages} file. */
public enum PatientLanguage {
    EN(Locale.ENGLISH),
    HI(Locale.of("hi"));

    private final Locale locale;

    PatientLanguage(Locale locale) {
        this.locale = locale;
    }

    public Locale locale() {
        return locale;
    }

    /** The language of a page shown in {@code locale}; English for any locale we have no texts for. */
    public static PatientLanguage of(Locale locale) {
        return locale != null && HI.locale.getLanguage().equals(locale.getLanguage()) ? HI : EN;
    }
}
