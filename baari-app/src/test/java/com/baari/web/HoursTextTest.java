package com.baari.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.baari.clinic.WorkingHours;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class HoursTextTest {

    @Test
    void daysInARowWithTheSameHoursAreJoined() {
        List<WorkingHours.Session> week = new ArrayList<>();
        for (DayOfWeek day : List.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)) {
            week.add(new WorkingHours.Session(day, LocalTime.of(9, 30), LocalTime.of(13, 30)));
        }
        week.add(new WorkingHours.Session(DayOfWeek.FRIDAY, LocalTime.of(17, 0), LocalTime.of(20, 0)));

        assertThat(HoursText.of(new WorkingHours(week)))
                .containsExactly("Mon–Wed 09:30–13:30", "Fri 09:30–13:30, 17:00–20:00");
    }

    @Test
    void patientsReadTimesWithAmAndPmAndDayNamesInTheirLanguage() {
        var hours = new WorkingHours(List.of(
                new WorkingHours.Session(DayOfWeek.MONDAY, LocalTime.of(9, 30), LocalTime.of(13, 30)),
                new WorkingHours.Session(DayOfWeek.TUESDAY, LocalTime.of(9, 30), LocalTime.of(13, 30))));

        assertThat(HoursText.forPatients(hours, Locale.ENGLISH))
                .containsExactly("Mon–Tue 9:30\u00a0am\u00a0–\u00a01:30\u00a0pm");
        assertThat(HoursText.forPatients(hours, Locale.forLanguageTag("hi")))
                .containsExactly("सोम–मंगल 9:30\u00a0am\u00a0–\u00a01:30\u00a0pm");
    }

    @Test
    void noHoursGiveNoLines() {
        assertThat(HoursText.of(WorkingHours.NONE)).isEmpty();
    }
}
