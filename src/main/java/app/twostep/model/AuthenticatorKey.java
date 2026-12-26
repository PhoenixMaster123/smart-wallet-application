package app.twostep.model;

import org.springframework.web.util.UriUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.Serializable;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * What an authenticator app and this application both know. From it and the time
 * they calculate the same six digits, each on its own (RFC 6238).
 */
public record AuthenticatorKey(byte[] secret) implements Serializable {

    private static final String ISSUER = "Smart Wallet";

    /** The algorithm, the digits and the seconds that apps expect if a key does not say otherwise. */
    private static final String ALGORITHM = "HmacSHA1";
    private static final int DIGITS = 1_000_000;
    private static final int STEP_SECONDS = 30;

    /** 160 bits, which are exactly 32 signs of five bits each. */
    private static final int BYTES = 20;
    private static final int SIGNS = 32;
    private static final String BASE_32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private static final SecureRandom RANDOM = new SecureRandom();

    public static AuthenticatorKey create() {
        byte[] secret = new byte[BYTES];
        RANDOM.nextBytes(secret);

        return new AuthenticatorKey(secret);
    }

    /** Which code it is time for. They are numbered since 1970. */
    public static long stepAt(Instant time) {
        return Math.floorDiv(time.getEpochSecond(), STEP_SECONDS);
    }

    /** What the app shows during that step. */
    public String codeFor(long step) {
        byte[] hash = sign(ByteBuffer.allocate(Long.BYTES).putLong(step).array());
        int offset = hash[hash.length - 1] & 0xf;
        int number = ByteBuffer.wrap(hash).getInt(offset) & Integer.MAX_VALUE;

        return String.format(Locale.ROOT, "%06d", number % DIGITS);
    }

    private byte[] sign(byte[] message) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));

            return mac.doFinal(message);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Every Java platform has " + ALGORITHM, e);
        }
    }

    /** For typing it into the app, in Base32. */
    public String text() {
        String digits = new BigInteger(1, secret).toString(SIGNS);

        return ("0".repeat(SIGNS - digits.length()) + digits).chars()
                .map(digit -> BASE_32.charAt(Character.digit(digit, SIGNS)))
                .mapToObj(Character::toString)
                .collect(Collectors.joining());
    }

    /** What the QR code says. On a phone, it opens the app as a link. */
    public String linkFor(String username) {
        String issuer = encode(ISSUER);

        return "otpauth://totp/%s:%s?secret=%s&issuer=%s".formatted(issuer, encode(username), text(), issuer);
    }

    private static String encode(String text) {
        return UriUtils.encode(text, StandardCharsets.UTF_8);
    }
}
