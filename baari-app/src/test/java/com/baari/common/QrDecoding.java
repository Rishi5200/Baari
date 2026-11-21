package com.baari.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Test helper: reads QR codes back with ZXing's own decoder, from modules or from our SVG. */
public final class QrDecoding {

    private QrDecoding() {}

    /** Decodes an SVG made by {@link QrCode#toSvg()} back to its text. */
    public static String decodeSvg(String svg) throws Exception {
        Matcher box = Pattern.compile("viewBox=\"0 0 (\\d+) \\d+\"").matcher(svg);
        assertThat(box.find()).as("viewBox in %s", svg).isTrue();
        int size = Integer.parseInt(box.group(1)) - 2 * QrCode.QUIET_ZONE;
        boolean[][] drawn = parseSvg(svg, size);
        return decode(size, (x, y) -> drawn[y][x]).getText();
    }

    /** Draws the modules at 4 px each, with the quiet zone, and reads them like a phone camera would. */
    public static Result decode(int size, BiPredicate<Integer, Integer> dark) throws Exception {
        int scale = 4;
        int side = (size + 2 * QrCode.QUIET_ZONE) * scale;
        int[] pixels = new int[side * side];
        for (int py = 0; py < side; py++) {
            for (int px = 0; px < side; px++) {
                int x = px / scale - QrCode.QUIET_ZONE;
                int y = py / scale - QrCode.QUIET_ZONE;
                boolean isDark = x >= 0 && y >= 0 && x < size && y < size && dark.test(x, y);
                pixels[py * side + px] = isDark ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(side, side, pixels)));
        return new QRCodeReader().decode(bitmap, Map.of(DecodeHintType.CHARACTER_SET, "UTF-8"));
    }

    public static boolean[][] parseSvg(String svg, int size) {
        boolean[][] drawn = new boolean[size][size];
        Matcher run = Pattern.compile("M(\\d+) (\\d+)h(\\d+)v1h-(\\d+)z").matcher(svg);
        while (run.find()) {
            int x = Integer.parseInt(run.group(1)) - QrCode.QUIET_ZONE;
            int y = Integer.parseInt(run.group(2)) - QrCode.QUIET_ZONE;
            int length = Integer.parseInt(run.group(3));
            assertThat(run.group(4)).isEqualTo(run.group(3));
            for (int i = 0; i < length; i++) {
                drawn[y][x + i] = true;
            }
        }
        return drawn;
    }
}
