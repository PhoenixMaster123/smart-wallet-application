package app.web;

import app.twostep.model.AuthenticatorKey;
import app.web.view.QrCode;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class QrCodeUTest {

    private static final Pattern BAR = Pattern.compile("M(\\d+) (\\d+)h(\\d+)v1h-(\\d+)z");

    private static final int PIXELS = 4;

    private static final int WHITE = 0xFFFFFF;

    @Test
    @DisplayName("The picture says what was put into it")
    void whenACodeIsDrawn_thenItCanBeRead() throws Exception {
        String link = AuthenticatorKey.create().linkFor("\u0418\u0432\u0430\u043D_77");

        assertThat(read(QrCode.of(link))).isEqualTo(link);
    }

    @Test
    @DisplayName("There is a light margin on every side, without which a camera does not find the code")
    void whenACodeIsDrawn_thenItHasAMargin() {
        QrCode code = QrCode.of("otpauth://totp/x");

        assertThat(BAR.matcher(code.path()).results()).isNotEmpty().allSatisfy(bar -> {
            assertThat(number(bar, 1)).isGreaterThanOrEqualTo(4);
            assertThat(number(bar, 2)).isBetween(4, code.size() - 5);
            assertThat(number(bar, 1) + number(bar, 3)).isLessThanOrEqualTo(code.size() - 4);
        });
        assertThat(BAR.matcher(code.path()).replaceAll("")).as("what is no bar").isEmpty();
    }

    @Test
    @DisplayName("The demo has the picture as a file. It leads to the key that the demo calculates its codes with")
    void whenTheDemoShowsItsPicture_thenItIsTheOneOfItsKey() throws Exception {
        String picture = Files.readString(Path.of("docs/app/images/two-step-key.svg"));
        String script = Files.readString(Path.of("docs/app/js/security.js"));
        int size = Integer.parseInt(find("viewBox=\"0 0 (\\d+) ", picture));

        assertThat(read(new QrCode(size, find(" d=\"([^\"]+)\"", picture))))
                .isEqualTo(find("LINK = `([^`]+)`", script).replace("${KEY}", find("KEY = '([A-Z2-7]{32})'", script)));
    }

    private static String find(String pattern, String text) {
        return Pattern.compile(pattern).matcher(text).results().findFirst().orElseThrow().group(1);
    }

    /**
     * Fills the bars like a browser and reads the picture. There is nothing else in it, and the reader has to
     * know that: it looks for the code as in a photo otherwise, and misses about one in a hundred.
     */
    static String read(QrCode code) throws Exception {
        int width = code.size() * PIXELS;
        int[] picture = new int[width * width];
        Arrays.fill(picture, WHITE);

        BAR.matcher(code.path()).results().forEach(bar -> {
            for (int y = number(bar, 2) * PIXELS; y < (number(bar, 2) + 1) * PIXELS; y++) {
                int start = y * width + number(bar, 1) * PIXELS;
                Arrays.fill(picture, start, start + number(bar, 3) * PIXELS, 0);
            }
        });

        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                new RGBLuminanceSource(width, width, picture))), Map.of(DecodeHintType.PURE_BARCODE, true)).getText();
    }

    private static int number(MatchResult bar, int group) {
        return Integer.parseInt(bar.group(group));
    }
}
