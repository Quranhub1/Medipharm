package medipharm.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Exact currency conversion helpers. Database monetary values are stored as integer minor units. */
public final class Money {
    private Money() {}

    public static long toMinorUnits(double amount) {
        if (!Double.isFinite(amount)) throw new IllegalArgumentException("Amount must be finite.");
        try {
            return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP)
                    .movePointRight(2).longValueExact();
        } catch (ArithmeticException failure) {
            throw new IllegalArgumentException("Amount is outside the supported range.", failure);
        }
    }

    public static long toMinorUnits(String amount) {
        if (amount == null || amount.isBlank()) throw new IllegalArgumentException("Enter an amount.");
        try {
            return new BigDecimal(amount.trim()).setScale(2, RoundingMode.HALF_UP)
                    .movePointRight(2).longValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException("Enter a valid amount with no more than two decimal places.", failure);
        }
    }

    public static double fromMinorUnits(long amount) { return amount / 100.0; }
    public static String format(long amount) {
        return BigDecimal.valueOf(amount, 2).setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }
}
