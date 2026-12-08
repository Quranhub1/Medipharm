package medipharm.security;

public final class PasswordPolicy {
    public static final int MIN_LENGTH = 10;
    private PasswordPolicy() {}

    public static void validate(char[] password) {
        if (password == null || password.length < MIN_LENGTH)
            throw new IllegalArgumentException("Password must contain at least 10 characters.");
        boolean upper = false, digit = false, symbol = false;
        for (char value : password) {
            upper |= Character.isUpperCase(value);
            digit |= Character.isDigit(value);
            symbol |= !Character.isLetterOrDigit(value);
        }
        if (!upper || !digit || !symbol)
            throw new IllegalArgumentException("Password must include an uppercase letter, a number, and a symbol.");
    }
}