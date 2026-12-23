package com.baari.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.baari.clinic.WorkingHours;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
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
    void noHoursGiveNoLines() {
        assertThat(HoursText.of(WorkingHours.NONE)).isEmpty();
    }
}
