package com.baari.queue;

import static org.assertj.core.api.Assertions.assertThat;

import com.baari.clinic.ClinicSettings;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class QueuePropertiesTest {

    private static final QueueProperties PLATFORM = new QueueProperties(3, 2, 2, 300, 3);

    @Test
    void aClinicThatChoseNothingFollowsThePlatform() {
        assertThat(PLATFORM.forClinic(ClinicSettings.NONE)).isEqualTo(PLATFORM);
    }

    @Test
    void everyChoiceReplacesItsOwnValue() {
        ClinicSettings all = new ClinicSettings(9, 0, 5, 1, 40, 6, 7);
        assertThat(PLATFORM.forClinic(all)).isEqualTo(new QueueProperties(0, 5, 1, 40, 6));
    }

    @Test
    void oneChoiceLeavesTheOthersAlone() {
        ClinicSettings one = new ClinicSettings(null, null, null, null, 40, null, null);
        assertThat(PLATFORM.forClinic(one)).isEqualTo(new QueueProperties(3, 2, 2, 40, 3));
    }
}
