package com.baari.queue;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class PatientLanguageTest {

    @Test
    void hindiIsRecognisedWithOrWithoutACountry() {
        assertThat(PatientLanguage.of(Locale.of("hi"))).isEqualTo(PatientLanguage.HI);
        assertThat(PatientLanguage.of(Locale.of("hi", "IN"))).isEqualTo(PatientLanguage.HI);
    }

    @Test
    void anythingElseIsEnglish() {
        assertThat(PatientLanguage.of(Locale.UK)).isEqualTo(PatientLanguage.EN);
        assertThat(PatientLanguage.of(Locale.FRENCH)).isEqualTo(PatientLanguage.EN);
        assertThat(PatientLanguage.of(null)).isEqualTo(PatientLanguage.EN);
    }
}
