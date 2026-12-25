package com.baari.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.baari.clinic.DaysOff;
import com.baari.clinic.DoctorProfile;
import com.baari.clinic.DoctorView;
import com.baari.clinic.WorkingHours;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** 14 November 2026 is a Saturday. */
@Tag("unit")
class DoctorCardsTest {

    private static final LocalDate SATURDAY = LocalDate.of(2026, 11, 14);
    private static final WorkingHours HOURS = new WorkingHours(List.of(
            new WorkingHours.Session(DayOfWeek.SATURDAY, LocalTime.of(9, 30), LocalTime.of(13, 30)),
            new WorkingHours.Session(DayOfWeek.SATURDAY, LocalTime.of(17, 0), LocalTime.of(20, 0)),
            new WorkingHours.Session(DayOfWeek.MONDAY, LocalTime.of(9, 30), LocalTime.of(13, 30))));

    private static DoctorCards.Card card(String name, WorkingHours hours, DaysOff off, LocalDateTime now) {
        var doctor =
                new DoctorView(UUID.randomUUID(), UUID.randomUUID(), name, null, true, hours, DoctorProfile.NONE, off);
        return DoctorCards.card(doctor, List.of(), now, Locale.ENGLISH);
    }

    @Test
    void todayListsWhatIsStillToCome() {
        assertThat(card("Dr. A", HOURS, null, SATURDAY.atTime(8, 0)).today())
                .containsExactly("9:30\u00a0am\u00a0–\u00a01:30\u00a0pm", "5:00\u00a0pm\u00a0–\u00a08:00\u00a0pm");
        assertThat(card("Dr. A", HOURS, null, SATURDAY.atTime(13, 30)).today())
                .containsExactly("5:00\u00a0pm\u00a0–\u00a08:00\u00a0pm");
        assertThat(card("Dr. A", HOURS, null, SATURDAY.atTime(8, 0)).next()).isNull();
    }

    @Test
    void afterTheLastSessionTheNextDayIsNamed() {
        DoctorCards.Card evening = card("Dr. A", HOURS, null, SATURDAY.atTime(20, 0));

        assertThat(evening.today()).isEmpty();
        assertThat(evening.next()).isEqualTo("Mon 16 Nov, 9:30\u00a0am");
    }

    @Test
    void onADayOffTheCardSaysSoAndWhenTheDoctorIsBack() {
        var off = new DaysOff(SATURDAY, SATURDAY.plusDays(2));
        DoctorCards.Card card = card("Dr. A", HOURS, off, SATURDAY.atTime(8, 0));

        assertThat(card.today()).isEmpty();
        assertThat(card.next()).isEqualTo("Sat 21 Nov, 9:30\u00a0am");
        assertThat(card.daysOff()).isEqualTo("14 Nov – 16 Nov");
    }

    @Test
    void daysOffDisappearOnceTheyAreOver() {
        var oneDay = new DaysOff(SATURDAY, SATURDAY);

        assertThat(DoctorCards.daysOff(oneDay, SATURDAY, Locale.ENGLISH)).isEqualTo("14 Nov");
        assertThat(DoctorCards.daysOff(oneDay, SATURDAY.plusDays(1), Locale.ENGLISH))
                .isNull();
        assertThat(DoctorCards.daysOff(null, SATURDAY, Locale.ENGLISH)).isNull();
    }

    @Test
    void withoutATimetableNothingIsPromised() {
        DoctorCards.Card card = card("Dr. A", WorkingHours.NONE, null, SATURDAY.atTime(8, 0));

        assertThat(card.today()).isEmpty();
        assertThat(card.next()).isNull();
        assertThat(card.week()).isEmpty();
    }

    @Test
    void theBadgeShowsTheNameNotTheTitle() {
        LocalDateTime now = SATURDAY.atTime(8, 0);
        assertThat(card("Dr. Neha Gill", HOURS, null, now).initial()).isEqualTo("N");
        assertThat(card("dr neha", HOURS, null, now).initial()).isEqualTo("n");
        assertThat(card("Drishti Rao", HOURS, null, now).initial()).isEqualTo("D");
        assertThat(card("डॉ. नेहा", HOURS, null, now).initial()).isEqualTo("न");
    }
}
