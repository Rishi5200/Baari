package com.baari.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.zxing.Result;
import com.google.zxing.ResultMetadataType;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("unit")
class QrCodeTest {

    private static final String POSTER_URL = "https://baari.example/j/sharma-clinic/dr-sharma";
    private static final String ROTATING_URL =
            "https://baari.example/j/sharma-clinic/dr-sharma?t=29876543&sig=Zm9vYmFyYmF6cXV4cXV1eHh5eg";

    @Test
    void decodingTheModulesGivesBackTheExactPosterUrl() throws Exception {
        QrCode qr = QrCode.encode(POSTER_URL);

        assertThat(QrDecoding.decode(qr.size(), qr::isDark).getText()).isEqualTo(POSTER_URL);
    }

    @Test
    void decodingTheModulesGivesBackTheExactRotatingUrl() throws Exception {
        QrCode qr = QrCode.encode(ROTATING_URL);

        assertThat(QrDecoding.decode(qr.size(), qr::isDark).getText()).isEqualTo(ROTATING_URL);
    }

    @Test
    void nonAsciiTextSurvivesTheRoundTrip() throws Exception {
        String text = "https://baari.example/j/क्लिनिक/opd";

        assertThat(QrDecoding.decode(QrCode.encode(text).size(), QrCode.encode(text)::isDark)
                        .getText())
                .isEqualTo(text);
    }

    @Test
    void theSvgDrawsExactlyTheModulesAndDecodesToTheSameUrl() throws Exception {
        QrCode qr = QrCode.encode(ROTATING_URL);
        boolean[][] drawn = QrDecoding.parseSvg(qr.toSvg(), qr.size());

        for (int y = 0; y < qr.size(); y++) {
            for (int x = 0; x < qr.size(); x++) {
                assertThat(drawn[y][x]).as("module %d,%d", x, y).isEqualTo(qr.isDark(x, y));
            }
        }
        assertThat(QrDecoding.decode(qr.size(), (x, y) -> drawn[y][x]).getText())
                .isEqualTo(ROTATING_URL);
    }

    @Test
    void usesMediumErrorCorrectionForPrinting() throws Exception {
        Result result = QrDecoding.decode(QrCode.encode(POSTER_URL).size(), QrCode.encode(POSTER_URL)::isDark);

        assertThat(QrCode.ERROR_CORRECTION.name()).isEqualTo("M");
        assertThat(result.getResultMetadata()).containsEntry(ResultMetadataType.ERROR_CORRECTION_LEVEL, "M");
    }

    @Test
    void theSvgHasTheFourModuleQuietZoneAndAWhiteBackground() {
        QrCode qr = QrCode.encode(POSTER_URL);
        int side = qr.size() + 8;
        String svg = qr.toSvg();

        assertThat(QrCode.QUIET_ZONE).isEqualTo(4);
        assertThat(svg).startsWith("<svg ").contains("viewBox=\"0 0 " + side + " " + side + "\"");
        assertThat(svg).contains("<rect width=\"" + side + "\" height=\"" + side + "\" fill=\"#fff\"/>");
        // Nothing is drawn inside the quiet zone: every run starts at x >= 4 and y >= 4 and ends before side - 4.
        Matcher run = Pattern.compile("M(\\d+) (\\d+)h(\\d+)").matcher(svg);
        while (run.find()) {
            int x = Integer.parseInt(run.group(1));
            int y = Integer.parseInt(run.group(2));
            int length = Integer.parseInt(run.group(3));
            assertThat(x).isGreaterThanOrEqualTo(4);
            assertThat(y).isBetween(4, side - 5);
            assertThat(x + length).isLessThanOrEqualTo(side - 4);
        }
    }

    @Test
    void theSvgUsesNoInlineStylesOrScripts() {
        String svg = QrCode.encode(POSTER_URL).toSvg();

        assertThat(svg).doesNotContain("style").doesNotContain("script").doesNotContain(POSTER_URL);
    }

    @Test
    void theLongestAllowedTextStillEncodes() throws Exception {
        String text = "https://baari.example/" + "a".repeat(QrCode.MAX_LENGTH - 22);
        assertThat(text).hasSize(QrCode.MAX_LENGTH);

        QrCode qr = QrCode.encode(text);

        assertThat(QrDecoding.decode(qr.size(), qr::isDark).getText()).isEqualTo(text);
    }

    @Test
    void overlongTextIsRefusedClearly() {
        String text = "a".repeat(QrCode.MAX_LENGTH + 1);

        assertThatThrownBy(() -> QrCode.encode(text))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("QR text is longer than 512 characters");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void emptyTextIsRefusedClearly(String text) {
        assertThatThrownBy(() -> QrCode.encode(text))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("QR text must not be empty");
    }
}
