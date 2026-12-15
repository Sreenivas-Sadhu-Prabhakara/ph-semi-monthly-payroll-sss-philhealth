package openmsme.payroll.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void parsesWhatAPayrollClerkTypes() {
        assertEquals(1_234_567L, Money.parse("12,345.67"));
        assertEquals(1_234_567L, Money.parse(" ₱12345.67 "));
        assertEquals(1_234_500L, Money.parse("12345"));
        assertEquals(1_234_500L, Money.parse("PHP 12,345.00"));
        assertEquals(50L, Money.parse("0.5"));
        assertEquals(0L, Money.parse(""));
        assertEquals(0L, Money.parse(null));
    }

    @Test
    void refusesWhatIsNotAnAmount() {
        assertThrows(IllegalArgumentException.class, () -> Money.parse("twelve"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("1.234"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("1e400"));
        assertThrows(IllegalArgumentException.class, () -> Money.check(99_999_999_999_999L));
        assertThrows(IllegalArgumentException.class, () -> Money.requireNotNegative(-1, "pay"));
    }

    @Test
    void formatsWithThousandsSeparatorsAndTwoDecimals() {
        assertEquals("0.00", Money.format(0));
        assertEquals("0.07", Money.format(7));
        assertEquals("1.00", Money.format(100));
        assertEquals("12,345.67", Money.format(1_234_567));
        assertEquals("1,000,000.00", Money.format(100_000_000));
        assertEquals("-500.25", Money.format(-50_025));
    }

    @Test
    void roundsARateToTheCentavoHalfUp() {
        // 5% of 1,234.57 is 61.7285 — the half-up centavo is 61.73, not 61.72.
        assertEquals(6_173L, Money.percent(123_457L, new BigDecimal("5")));
        assertEquals(0L, Money.percent(123_457L, BigDecimal.ZERO));
        assertEquals(123_457L, Money.percent(123_457L, new BigDecimal("100")));
        // 20% of 5,633.33 is 1,126.666 — rounds to 1,126.67.
        assertEquals(112_667L, Money.percent(563_333L, new BigDecimal("20")));
    }

    @Test
    void dividesWithoutLosingACentavoToBinaryFloat() {
        // 20,000.00 x 12 / 313 is 766.773... a double would land on 766.7731629392971.
        assertEquals(76_677L, Money.share(2_000_000L * 12, 1, 313));
        assertThrows(IllegalArgumentException.class, () -> Money.share(100, 1, 0));
    }

    @Test
    void clampsBetweenAFloorAndACeiling() {
        assertEquals(1_000_000L, Money.clamp(500_000L, 1_000_000L, 10_000_000L));
        assertEquals(10_000_000L, Money.clamp(50_000_000L, 1_000_000L, 10_000_000L));
        assertEquals(2_500_000L, Money.clamp(2_500_000L, 1_000_000L, 10_000_000L));
        assertThrows(IllegalArgumentException.class, () -> Money.clamp(1, 100, 10));
    }
}
