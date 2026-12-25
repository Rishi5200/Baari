package com.baari.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.baari.common.InvalidRequestException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** When a doctor is in: weekly hours together with days off. 14 November 2026 is a Saturday. */
@Tag("unit")
class DoctorViewTest {

    private static final LocalDate SATURDAY = LocalDate.of(2026, 11, 14);
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 16);
    private static final WorkingHours.Session SATURDAY_MORNING =
            new WorkingHours.Session(DayOfWeek.SATURDAY, LocalTime.of(9, 30), LocalTime.of(13, 30));
    private static final WorkingHours HOURS = new WorkingHours(List.of(
            SATURDAY_MORNING, new WorkingHours.Session(DayOfWeek.MONDAY, LocalTime.of(10, 0), LocalTime.of(14, 0))));

    private static DoctorView doctor(WorkingHours hours, DaysOff off) {
        return new DoctorView(
                UUID.randomUUID(), UUID.randomUUID(), "Dr. A", null, true, hours, DoctorProfile.NONE, off);
    }

    @Test
    void theWeeklyHoursCountUnlessItIsADayOff() {
        assertThat(doctor(HOURS, null).sessionsOn(SATURDAY)).containsExactly(SATURDAY_MORNING);
        assertThat(doctor(HOURS, null).sessionsOn(SATURDAY.plusDays(1))).isEmpty();
        assertThat(doctor(HOURS, new DaysOff(SATURDAY, SATURDAY)).sessionsOn(SATURDAY))
                .isEmpty();
        assertThat(doctor(HOURS, new DaysOff(SATURDAY, SATURDAY)).sessionsOn(MONDAY))
                .hasSize(1);
    }

    @Test
    void theNextStartIsLaterTodayOrOnTheNextWorkingDay() {
        DoctorView doctor = doctor(HOURS, null);
        LocalDateTime start = SATURDAY.atTime(9, 30);

        assertThat(doctor.nextStart(SATURDAY.atTime(8, 0))).contains(start);
        assertThat(doctor.nextStart(start)).contains(MONDAY.atTime(10, 0));
        assertThat(doctor.nextStart(SATURDAY.atTime(20, 0))).contains(MONDAY.atTime(10, 0));
    }

    @Test
    void theNextStartSkipsDaysOffEvenAWholeYear() {
        assertThat(doctor(HOURS, new DaysOff(MONDAY, MONDAY)).nextStart(SATURDAY.atTime(20, 0)))
                .contains(SATURDAY.plusDays(7).atTime(9, 30));
        assertThat(doctor(HOURS, new DaysOff(SATURDAY, SATURDAY.plusDays(366))).nextStart(SATURDAY.atTime(8, 0)))
                .isPresent();
    }

    @Test
    void withoutATimetableThereIsNoNextStart() {
        assertThat(doctor(WorkingHours.NONE, null).nextStart(SATURDAY.atTime(8, 0)))
                .isEmpty();
    }

    @Test
    void daysOffIncludeBothEnds() {
        var off = new DaysOff(SATURDAY, MONDAY);

        assertThat(off.covers(SATURDAY.minusDays(1))).isFalse();
        assertThat(off.covers(SATURDAY)).isTrue();
        assertThat(off.covers(MONDAY)).isTrue();
        assertThat(off.covers(MONDAY.plusDays(1))).isFalse();
    }

    @Test
    void daysOffTheWrongWayRoundOrLongerThanAYearAreRefused() {
        assertThatThrownBy(() -> new DaysOff(MONDAY, SATURDAY)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> new DaysOff(SATURDAY, SATURDAY.plusDays(367)))
                .isInstanceOf(InvalidRequestException.class);
    }
}
