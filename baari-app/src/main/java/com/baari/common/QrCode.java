package com.baari.common;

import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.google.zxing.qrcode.encoder.ByteMatrix;
import com.google.zxing.qrcode.encoder.Encoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * A QR code for a join link, as a grid of modules and as SVG (ADR 0017). Pure: ZXing core only
 * computes the modules; drawing them is plain string building, so no image library is needed and
 * the result can be inlined into a page or served as {@code image/svg+xml} under the strict CSP.
 */
public final class QrCode {

    /**
     * Longest text we encode. Our links are well under 200 characters; a longer one would mean a
     * denser code that cheap phone cameras struggle with on a printed poster, so refuse it clearly.
     */
    public static final int MAX_LENGTH = 512;

    /** Blank border in modules. The QR spec asks for 4; scanners fail more often with less. */
    public static final int QUIET_ZONE = 4;

    /**
     * M recovers about 15% damage: enough for a creased or smudged poster without making the code
     * as dense as Q or H would. A URL has no use for higher levels.
     */
    public static final ErrorCorrectionLevel ERROR_CORRECTION = ErrorCorrectionLevel.M;

    private final boolean[][] dark; // [y][x], without the quiet zone

    private QrCode(boolean[][] dark) {
        this.dark = dark;
    }

    /** Encodes the text (UTF-8). Empty, blank or longer than {@link #MAX_LENGTH} is refused. */
    public static QrCode encode(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("QR text must not be empty");
        }
        if (text.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("QR text is longer than " + MAX_LENGTH + " characters");
        }
        ByteMatrix matrix;
        try {
            matrix = Encoder.encode(
                            text, ERROR_CORRECTION, Map.of(EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name()))
                    .getMatrix();
        } catch (WriterException e) {
            // Only reachable for text no QR version can hold, which MAX_LENGTH already rules out.
            throw new IllegalArgumentException("QR text cannot be encoded", e);
        }
        boolean[][] dark = new boolean[matrix.getHeight()][matrix.getWidth()];
        for (int y = 0; y < matrix.getHeight(); y++) {
            for (int x = 0; x < matrix.getWidth(); x++) {
                dark[y][x] = matrix.get(x, y) == 1;
            }
        }
        return new QrCode(dark);
    }

    /** Modules per side, without the quiet zone. */
    public int size() {
        return dark.length;
    }

    public boolean isDark(int x, int y) {
        return dark[y][x];
    }

    /**
     * SVG with one unit per module and the quiet zone included. One path of horizontal runs keeps
     * it small (about 2 KB for a join link). Colours are attributes, not inline styles, because
     * the CSP has no {@code 'unsafe-inline'} for styles. No width or height: the page's CSS sizes it.
     */
    public String toSvg() {
        int side = size() + 2 * QUIET_ZONE;
        StringBuilder path = new StringBuilder();
        for (int y = 0; y < size(); y++) {
            int x = 0;
            while (x < size()) {
                if (!dark[y][x]) {
                    x++;
                    continue;
                }
                int start = x;
                while (x < size() && dark[y][x]) {
                    x++;
                }
                path.append('M')
                        .append(start + QUIET_ZONE)
                        .append(' ')
                        .append(y + QUIET_ZONE)
                        .append('h')
                        .append(x - start)
                        .append("v1h-")
                        .append(x - start)
                        .append('z');
            }
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + side + " " + side
                + "\" shape-rendering=\"crispEdges\" role=\"img\" aria-label=\"QR code\">"
                + "<rect width=\"" + side + "\" height=\"" + side + "\" fill=\"#fff\"/>"
                + "<path fill=\"#000\" d=\"" + path + "\"/></svg>";
    }
}
