package medipharm.security;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Argon2id password hashing with transparent PBKDF2-SHA256 verification
 * for credentials created by older Medipharm releases.
 *
 * Stored Argon2id hashes use the standard PHC string format, so parameters
 * travel with the hash and can be upgraded without a database schema change.
 */
public final class PasswordHasher {
    private static final int ARGON2_MEMORY_KIB = 65_536; // 64 MiB
    private static final int ARGON2_ITERATIONS = 3;
    private static final int ARGON2_PARALLELISM = 1;
    private static final int HASH_BYTES = 32;
    private static final int SALT_BYTES = 16;
    private static final int LEGACY_PBKDF2_ITERATIONS = 210_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {}

    public static String newSalt() {
        byte[] bytes = new byte[SALT_BYTES];
        RANDOM.nextBytes(bytes);
        try {
            return Base64.getEncoder().encodeToString(bytes);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    /** Creates a new Argon2id PHC hash using the supplied Base64-encoded random salt. */
    public static String hash(char[] password, String salt) {
        if (password == null) throw new IllegalArgumentException("Password is required.");
        byte[] saltBytes = null;
        byte[] derived = new byte[HASH_BYTES];
        try {
            saltBytes = Base64.getDecoder().decode(salt);
            if (saltBytes.length < SALT_BYTES) {
                throw new IllegalArgumentException("Password salt must contain at least 16 bytes.");
            }

            Argon2Parameters parameters = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withIterations(ARGON2_ITERATIONS)
                    .withMemoryAsKB(ARGON2_MEMORY_KIB)
                    .withParallelism(ARGON2_PARALLELISM)
                    .withSalt(saltBytes)
                    .build();
            Argon2BytesGenerator generator = new Argon2BytesGenerator();
            generator.init(parameters);
            generator.generateBytes(password, derived);

            return "$argon2id$v=19$m=" + ARGON2_MEMORY_KIB
                    + ",t=" + ARGON2_ITERATIONS
                    + ",p=" + ARGON2_PARALLELISM
                    + "$" + Base64.getEncoder().withoutPadding().encodeToString(saltBytes)
                    + "$" + Base64.getEncoder().withoutPadding().encodeToString(derived);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Password hashing is unavailable.", e);
        } finally {
            if (saltBytes != null) Arrays.fill(saltBytes, (byte) 0);
            Arrays.fill(derived, (byte) 0);
        }
    }

    /**
     * Verifies both current Argon2id hashes and legacy PBKDF2-SHA256 hashes.
     * The separate salt argument is used only for legacy hashes; Argon2id
     * carries its own salt in the PHC string.
     */
    public static boolean verify(char[] password, String salt, String expected) {
        if (password == null || expected == null) return false;
        if (expected.startsWith("$argon2id$")) {
            try {
                return verifyArgon2id(password, expected);
            } catch (IllegalArgumentException | IllegalStateException e) {
                return false;
            }
        }
        if (salt == null || salt.isBlank() || expected.startsWith("$")) return false;
        return verifyLegacyPbkdf2(password, salt, expected);
    }

    /** True for legacy hashes or Argon2id hashes whose cost parameters need upgrading. */
    public static boolean needsRehash(String encodedHash) {
        if (encodedHash == null || !encodedHash.startsWith("$argon2id$")) return true;
        try {
            String[] parts = encodedHash.split("\\$", -1);
            if (parts.length != 6 || !"argon2id".equals(parts[1]) || !"v=19".equals(parts[2])) {
                return true;
            }
            int[] costs = parseCosts(parts[3]);
            return costs[0] != ARGON2_MEMORY_KIB
                    || costs[1] != ARGON2_ITERATIONS
                    || costs[2] != ARGON2_PARALLELISM;
        } catch (RuntimeException invalidHash) {
            return true;
        }
    }

    private static boolean verifyArgon2id(char[] password, String encodedHash) {
        String[] parts = encodedHash.split("\\$", -1);
        if (parts.length != 6 || !"argon2id".equals(parts[1]) || !"v=19".equals(parts[2])) {
            return false;
        }

        int[] costs = parseCosts(parts[3]);
        int memory = costs[0], iterations = costs[1], parallelism = costs[2];
        // Bound parameters before allocating memory to protect login from malformed database values.
        if (memory < 8 * parallelism || memory > 262_144
                || iterations < 1 || iterations > 10
                || parallelism < 1 || parallelism > 4) {
            return false;
        }

        byte[] saltBytes = null;
        byte[] expectedBytes = null;
        byte[] actualBytes = null;
        try {
            saltBytes = Base64.getDecoder().decode(parts[4]);
            expectedBytes = Base64.getDecoder().decode(parts[5]);
            if (saltBytes.length < SALT_BYTES || saltBytes.length > 64
                    || expectedBytes.length != HASH_BYTES) return false;

            Argon2Parameters parameters = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withIterations(iterations)
                    .withMemoryAsKB(memory)
                    .withParallelism(parallelism)
                    .withSalt(saltBytes)
                    .build();
            actualBytes = new byte[expectedBytes.length];
            Argon2BytesGenerator generator = new Argon2BytesGenerator();
            generator.init(parameters);
            generator.generateBytes(password, actualBytes);
            return MessageDigest.isEqual(actualBytes, expectedBytes);
        } finally {
            if (saltBytes != null) Arrays.fill(saltBytes, (byte) 0);
            if (expectedBytes != null) Arrays.fill(expectedBytes, (byte) 0);
            if (actualBytes != null) Arrays.fill(actualBytes, (byte) 0);
        }
    }

    private static int[] parseCosts(String encodedCosts) {
        int memory = -1, iterations = -1, parallelism = -1;
        for (String part : encodedCosts.split(",")) {
            String[] pair = part.split("=", 2);
            if (pair.length != 2) throw new IllegalArgumentException("Invalid Argon2 parameters.");
            int value = Integer.parseInt(pair[1]);
            switch (pair[0]) {
                case "m" -> memory = value;
                case "t" -> iterations = value;
                case "p" -> parallelism = value;
                default -> throw new IllegalArgumentException("Unknown Argon2 parameter.");
            }
        }
        if (memory < 0 || iterations < 0 || parallelism < 0) {
            throw new IllegalArgumentException("Incomplete Argon2 parameters.");
        }
        return new int[]{memory, iterations, parallelism};
    }

    private static boolean verifyLegacyPbkdf2(char[] password, String salt, String expected) {
        PBEKeySpec spec = null;
        byte[] saltBytes = null;
        byte[] actual = null;
        byte[] expectedBytes = null;
        try {
            saltBytes = Base64.getDecoder().decode(salt);
            expectedBytes = Base64.getDecoder().decode(expected);
            if (expectedBytes.length != HASH_BYTES) return false;
            spec = new PBEKeySpec(password, saltBytes, LEGACY_PBKDF2_ITERATIONS, HASH_BYTES * 8);
            actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
            return MessageDigest.isEqual(actual, expectedBytes);
        } catch (Exception invalidOrUnavailableHash) {
            return false;
        } finally {
            if (spec != null) spec.clearPassword();
            if (saltBytes != null) Arrays.fill(saltBytes, (byte) 0);
            if (actual != null) Arrays.fill(actual, (byte) 0);
            if (expectedBytes != null) Arrays.fill(expectedBytes, (byte) 0);
        }
    }
}
