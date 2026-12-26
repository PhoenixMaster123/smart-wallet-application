package app.twostep.model;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

/**
 * A QR code for an {@code <svg>}.
 *
 * @param size of its sides, with the margin
 * @param path its dark parts, one bar for each run in a row
 */
public record QrCode(int size, String path) {

    public static QrCode of(String text) {

        BitMatrix squares = draw(text);
        StringBuilder path = new StringBuilder();

        for (int y = 0; y < squares.getHeight(); y++) {
            for (int x = 0; x < squares.getWidth(); x++) {
                int start = x;
                while (x < squares.getWidth() && squares.get(x, y)) {
                    x++;
                }
                if (x > start) {
                    path.append("M%d %dh%dv1h-%dz".formatted(start, y, x - start, x - start));
                }
            }
        }
        return new QrCode(squares.getWidth(), path.toString());
    }

    private static BitMatrix draw(String text) {
        try {
            // It cannot be drawn smaller than one unit for each of its squares, so it gets that size
            return new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0);
        } catch (WriterException e) {
            throw new IllegalArgumentException("This is too long for a QR code", e);
        }
    }
}
