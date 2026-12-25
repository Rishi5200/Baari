package com.baari.eta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.baari.clinic.DaysOff;
import com.baari.clinic.DoctorProfile;
import com.baari.clinic.DoctorView;
import com.baari.clinic.WorkingHours;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class DoctorPresenceTest {

    private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");
    /** Saturdays 09:30 to 13:30 and 17:00 to 20:00. */
    private static final WorkingHours HOURS = new WorkingHours(List.of(
            new WorkingHours.Session(DayOfWeek.SATURDAY, LocalTime.of(9, 30), LocalTime.of(13, 30)),
            new WorkingHours.Session(DayOfWeek.SATURDAY, LocalTime.of(17, 0), LocalTime.of(20, 0))));

    /** Saturday 14 November 2026 in Kolkata. */
    private static Instant at(String time) {
        return Instant.parse("2026-11-14T" + time + ":00+05:30");
    }

    private static DoctorPresence idle(String now) {
        return DoctorPresence.of(HOURS, null, at(now), KOLKATA);
    }

    @Test
    void withoutATimetableTheDoctorIsHere() {
        assertThat(DoctorPresence.of(WorkingHours.NONE, null, at("03:00"), KOLKATA))
                .isEqualTo(DoctorPresence.HERE);
    }

    @Test
    void betweenSessionsTheNextStartCounts() {
        assertThat(idle("08:00")).isEqualTo(DoctorPresence.coming(at("09:30")));
        assertThat(idle("09:29")).isEqualTo(DoctorPresence.coming(at("09:30")));
        assertThat(idle("13:30")).isEqualTo(DoctorPresence.coming(at("17:00")));
        assertThat(idle("16:59")).isEqualTo(DoctorPresence.coming(at("17:00")));
    }

    @Test
    void duringASessionTheDoctorIsHereEvenIfNobodyHasBeenCalled() {
        assertThat(idle("09:30")).isEqualTo(DoctorPresence.HERE);
        assertThat(idle("13:29")).isEqualTo(DoctorPresence.HERE);
        assertThat(idle("17:00")).isEqualTo(DoctorPresence.HERE);
    }

    @Test
    void afterTheLastSessionAndOnOtherDaysTheDoctorIsAway() {
        assertThat(idle("20:00")).isEqualTo(DoctorPresence.AWAY);
        assertThat(DoctorPresence.of(HOURS, null, Instant.parse("2026-11-15T10:00:00+05:30"), KOLKATA))
                .isEqualTo(DoctorPresence.AWAY);
    }

    @Test
    void aDoctorActiveInTheLastHalfHourIsHereWhateverTheHoursSay() {
        assertThat(DoctorPresence.of(HOURS, at("09:10"), at("09:15"), KOLKATA)).isEqualTo(DoctorPresence.HERE);
        assertThat(DoctorPresence.of(HOURS, at("13:28"), at("13:58"), KOLKATA)).isEqualTo(DoctorPresence.HERE);
        assertThat(DoctorPresence.of(HOURS, at("13:28"), at("13:59"), KOLKATA))
                .isEqualTo(DoctorPresence.coming(at("17:00")));
    }

    @Test
    void onADayOffTheDoctorIsAwayUnlessTheyWereJustSeenAtWork() {
        LocalDate day = LocalDate.of(2026, 11, 14);
        for (WorkingHours hours : List.of(HOURS, WorkingHours.NONE)) {
            DoctorView off = doctor(hours, new DaysOff(day, day));
            assertThat(DoctorPresence.of(off, null, at("08:00"), KOLKATA)).isEqualTo(DoctorPresence.AWAY);
            assertThat(DoctorPresence.of(off, null, at("10:00"), KOLKATA)).isEqualTo(DoctorPresence.AWAY);
            assertThat(DoctorPresence.of(off, at("09:50"), at("10:00"), KOLKATA))
                    .isEqualTo(DoctorPresence.HERE);
        }
        DoctorView offTomorrow = doctor(HOURS, new DaysOff(day.plusDays(1), day.plusDays(1)));
        assertThat(DoctorPresence.of(offTomorrow, null, at("10:00"), KOLKATA)).isEqualTo(DoctorPresence.HERE);
    }

    private static DoctorView doctor(WorkingHours hours, DaysOff off) {
        return new DoctorView(
                UUID.randomUUID(), UUID.randomUUID(), "Dr. A", null, true, hours, DoctorProfile.NONE, off);
    }

    @Test
    void theArrivalTimeGoesWithComingOnly() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DoctorPresence(DoctorPresence.Status.HERE, at("09:30")));
        assertThatIllegalArgumentException().isThrownBy(() -> new DoctorPresence(DoctorPresence.Status.COMING, null));
    }
}
