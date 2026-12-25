package com.baari.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class PlainTextTest {

    @Test
    void ordinaryNamesStayAsTheyAre() {
        assertThat(PlainText.clean("  Asha O'Brien-Verma ")).isEqualTo("Asha O'Brien-Verma");
        assertThat(PlainText.clean("आशा वर्मा")).isEqualTo("आशा वर्मा");
    }

    /** Some Hindi spellings need these invisible joiners. */
    @Test
    void keepsTheJoinersOfHindi() {
        assertThat(PlainText.clean("क्\u200Dष र्\u200Cय")).isEqualTo("क्\u200Dष र्\u200Cय");
    }

    @Test
    void removesControlCharactersAndDirectionMarks() {
        assertThat(PlainText.clean("As\u0000ha\n\u202EVer\u2066ma\u200F")).isEqualTo("AshaVerma");
        assertThat(PlainText.clean("\u0000 \u202E\t")).isEmpty();
    }
}
