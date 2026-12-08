package medipharm.security;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Arrays;

public final class PasswordHasher {
    private static final int ITERATIONS = 210_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {}

    public static String newSalt() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        try {
            return Base64.getEncoder().encodeToString(bytes);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    public static String hash(char[] password, String salt) {
        if (password == null) throw new IllegalArgumentException("Password is required.");
        PBEKeySpec spec = null;
        byte[] result = null;
        try {
            spec = new PBEKeySpec(password, Base64.getDecoder().decode(salt), ITERATIONS, 256);
            result = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
            return Base64.getEncoder().encodeToString(result);
        } catch (Exception e) {
            throw new IllegalStateException("Password hashing is unavailable.", e);
        } finally {
            if (spec != null) spec.clearPassword();
            if (result != null) Arrays.fill(result, (byte) 0);
        }
    }

    public static boolean verify(char[] password, String salt, String expected) {
        if (password == null || salt == null || expected == null) return false;
        byte[] actual = null;
        byte[] expectedBytes = null;
        try {
            actual = Base64.getDecoder().decode(hash(password, salt));
            expectedBytes = Base64.getDecoder().decode(expected);
            return MessageDigest.isEqual(actual, expectedBytes);
        } catch (IllegalArgumentException e) {
            return false;
        } finally {
            if (actual != null) Arrays.fill(actual, (byte) 0);
            if (expectedBytes != null) Arrays.fill(expectedBytes, (byte) 0);
        }
    }
}