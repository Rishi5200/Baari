package com.baari.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.baari.clinic.WorkingHours.Session;
import com.baari.common.InvalidRequestException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

@Tag("unit")
class WorkingHoursTest {

    private static Session session(DayOfWeek day, String start, String end) {
        return new Session(day, LocalTime.parse(start), LocalTime.parse(end));
    }

    private static final Session MORNING = session(DayOfWeek.MONDAY, "09:30", "13:30");
    private static final Session EVENING = session(DayOfWeek.MONDAY, "17:00", "20:00");
    private static final Session TUESDAY = session(DayOfWeek.TUESDAY, "09:00", "12:00");

    @Test
    void sessionsAreSortedAndFoundByDay() {
        WorkingHours hours = new WorkingHours(List.of(TUESDAY, EVENING, MORNING));

        assertThat(hours.sessions()).containsExactly(MORNING, EVENING, TUESDAY);
        assertThat(hours.on(DayOfWeek.MONDAY)).containsExactly(MORNING, EVENING);
        assertThat(hours.on(DayOfWeek.SUNDAY)).isEmpty();
        assertThat(hours.isEmpty()).isFalse();
        assertThat(WorkingHours.NONE.isEmpty()).isTrue();
    }

    @Test
    void aSessionMustEndAfterItStarts() {
        assertThatThrownBy(() -> session(DayOfWeek.FRIDAY, "10:00", "10:00"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Friday");
        assertThatThrownBy(() -> session(DayOfWeek.FRIDAY, "22:00", "02:00"))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void sessionsOfADayMayTouchButNotOverlap() {
        Session next = session(DayOfWeek.MONDAY, "13:30", "15:00");
        assertThat(new WorkingHours(List.of(MORNING, next)).sessions()).hasSize(2);

        Session clash = session(DayOfWeek.MONDAY, "13:29", "15:00");
        assertThatThrownBy(() -> new WorkingHours(List.of(clash, MORNING)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("overlap");
    }

    @Test
    void theStoredJsonReadsBackTheSame() {
        JsonMapper json = JsonMapper.builder().build();
        WorkingHours hours = new WorkingHours(List.of(MORNING, EVENING));

        String stored = json.writeValueAsString(hours);

        assertThat(stored).doesNotContain("empty");
        assertThat(json.readValue(stored, WorkingHours.class)).isEqualTo(hours);
    }
}
