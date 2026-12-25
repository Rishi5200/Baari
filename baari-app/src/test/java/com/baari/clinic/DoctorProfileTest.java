package com.baari.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.baari.common.InvalidRequestException;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class DoctorProfileTest {

    private static DoctorProfile treating(List<String> problems) {
        return new DoctorProfile(null, null, problems, null, null);
    }

    @Test
    void blanksAreLeftOutAndProblemsNamedOnce() {
        var profile =
                new DoctorProfile("  General physician ", " ", List.of(" Fever", "", "Cough ", "Fever"), "", null);

        assertThat(profile.speciality()).isEqualTo("General physician");
        assertThat(profile.qualifications()).isNull();
        assertThat(profile.about()).isNull();
        assertThat(profile.treats()).containsExactly("Fever", "Cough");
    }

    @Test
    void nothingFilledInIsTheSameAsNone() {
        assertThat(new DoctorProfile("", "", null, "", null)).isEqualTo(DoctorProfile.NONE);
    }

    @Test
    void aLongListOrASentenceInsteadOfAListIsRefused() {
        List<String> twelve =
                IntStream.range(0, 12).mapToObj(i -> "problem " + i).toList();
        assertThat(treating(twelve).treats()).hasSize(12);
        List<String> thirteen =
                IntStream.range(0, 13).mapToObj(i -> "problem " + i).toList();
        assertThatThrownBy(() -> treating(thirteen))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("at most 12");

        assertThat(treating(List.of("x".repeat(40))).treats()).hasSize(1);
        assertThatThrownBy(() -> treating(Collections.singletonList("x".repeat(41))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("commas");
    }
}
