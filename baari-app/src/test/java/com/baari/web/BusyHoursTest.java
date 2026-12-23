package com.baari.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.baari.analytics.DailyReport.HourCount;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class BusyHoursTest {

    @Test
    void noArrivalsGiveAnEmptyTable() {
        assertThat(BusyHours.of(List.of())).isEqualTo(new BusyHours(List.of(), List.of()));
    }

    @Test
    void theTableCoversEveryWeekdayAndEveryHourBetweenTheFirstAndTheLast() {
        BusyHours table = BusyHours.of(List.of(new HourCount(1, 9, 4), new HourCount(7, 12, 1)));

        assertThat(table.hours()).containsExactly(9, 10, 11, 12);
        assertThat(table.rows())
                .extracting(BusyHours.Row::weekday)
                .containsExactly("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun");
        assertThat(table.rows())
                .allSatisfy(row ->
                        assertThat(row.cells()).extracting(BusyHours.Cell::hour).containsExactly(9, 10, 11, 12));
        assertThat(table.rows().getFirst().cells().getFirst().patients()).isEqualTo(4);
        assertThat(table.rows().getLast().cells().getLast().patients()).isEqualTo(1);
    }

    @Test
    void shadesAreRelativeToTheBusiestCellAndOnlyAnEmptyCellHasNone() {
        BusyHours table = BusyHours.of(List.of(
                new HourCount(1, 9, 100), new HourCount(1, 10, 41), new HourCount(1, 11, 1), new HourCount(2, 9, 40)));

        assertThat(table.rows().get(0).cells())
                .extracting(BusyHours.Cell::level)
                .containsExactly(5, 3, 1);
        assertThat(table.rows().get(1).cells())
                .extracting(BusyHours.Cell::level)
                .containsExactly(2, 0, 0);
    }
}
