package com.baari.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.baari.clinic.QrMode;
import com.baari.clinic.QueueMode;
import com.baari.common.ValidationPatterns;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class QueueFormTest {

    private static String slug(String typed, String name) {
        return new QueueForm(typed, name, QueueMode.POOL, QrMode.STATIC, "A", List.of()).slugOrFromName();
    }

    @Test
    void theLinkNameIsMadeFromTheNameUnlessOneIsTyped() {
        assertThat(slug("opd", "General OPD")).isEqualTo("opd");
        assertThat(slug("", "Dr. Sharma")).isEqualTo("dr-sharma");
        assertThat(slug(null, "  Café – Room 2! ")).isEqualTo("cafe-room-2");
    }

    @Test
    void aNewQueueStartsWithTheNextFreeLetter() {
        assertThat(QueueForm.empty(List.of()).displayCodePrefix()).isEqualTo("A");
        assertThat(QueueForm.empty(List.of("A", "C")).displayCodePrefix()).isEqualTo("B");
        List<String> all = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
                .chars()
                .mapToObj(Character::toString)
                .toList();
        assertThat(QueueForm.empty(all).displayCodePrefix()).isEqualTo("A");
    }

    @Test
    void aNameWithoutLatinLettersGivesNone() {
        assertThat(slug("", "सामान्य")).isEmpty();
    }

    @Test
    void aLongNameStillGivesAValidLinkName() {
        assertThat(slug("", "a".repeat(59) + " bcd"))
                .matches(ValidationPatterns.SLUG)
                .hasSize(59);
    }
}
