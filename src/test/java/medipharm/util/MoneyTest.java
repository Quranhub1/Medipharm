package medipharm.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MoneyTest {
    @Test void convertsCurrencyToExactMinorUnits() {
        assertEquals(1235L, Money.toMinorUnits(12.345));
        assertEquals(199L, Money.toMinorUnits("1.99"));
        assertEquals(0.1, Money.fromMinorUnits(10));
        assertEquals("1234.56", Money.format(123456));
    }

    @Test void rejectsNonFiniteAndMalformedAmounts() {
        assertThrows(IllegalArgumentException.class, () -> Money.toMinorUnits(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> Money.toMinorUnits("not-money"));
    }
}
