package openmsme.payroll.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

class RatesTest {

    private final Rates rates = Fixtures.rates();

    @Test
    void readsTheSssRowForAMonthlyCompensation() {
        assertEquals(1_000_000L, rates.sss().rowFor(500_000L).monthlySalaryCredit());
        assertEquals(1_000_000L, rates.sss().rowFor(999_999L).monthlySalaryCredit());
        assertEquals(1_500_000L, rates.sss().rowFor(1_000_000L).monthlySalaryCredit());
        assertEquals(2_500_000L, rates.sss().rowFor(2_000_000L).monthlySalaryCredit());
        // The open-ended last row covers everything above it, however large.
        assertEquals(2_500_000L, rates.sss().rowFor(99_000_000L).monthlySalaryCredit());
    }

    @Test
    void refusesAnSssScheduleThatCannotBeReadUnambiguously() {
        Rates.SssBracket a = new Rates.SssBracket(0, 0, 100, 1, 1, 1, 0, 0);
        Rates.SssBracket b = new Rates.SssBracket(1000, 2000, 200, 1, 1, 1, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> new Rates.Sss(Fixtures.CHECKED, List.of()));
        // Only the last row may be open-ended, or a compensation matches two rows.
        assertThrows(IllegalArgumentException.class, () -> new Rates.Sss(Fixtures.CHECKED, List.of(a, b)));
        // Rows out of order would make the first match the wrong one.
        assertThrows(IllegalArgumentException.class, () -> new Rates.Sss(Fixtures.CHECKED, List.of(b,
                new Rates.SssBracket(500, 900, 100, 1, 1, 1, 0, 0))));
        assertThrows(IllegalArgumentException.class, () -> new Rates.SssBracket(2000, 1000, 100, 1, 1, 1, 0, 0));
    }

    @Test
    void appliesTheWithholdingBracketToTheExcessOverItsFloor() {
        // Below the first threshold there is no tax at all.
        assertEquals(0L, rates.withholding().taxOn(1_000_000L));
        assertEquals(0L, rates.withholding().taxOn(0L));
        assertEquals(0L, rates.withholding().taxOn(-5_000L));
        // Just inside the 15% bracket: 15% of one centavo over the floor, rounded up to a centavo.
        assertEquals(0L, rates.withholding().taxOn(1_041_667L));
        assertEquals(15L, rates.withholding().taxOn(1_041_767L));
        // 22,300.00 falls in the 20% bracket: 937.50 + 20% of 5,633.33.
        assertEquals(93_750L + 112_667L, rates.withholding().taxOn(2_230_000L));
    }

    @Test
    void refusesAWithholdingTableThatDoesNotStartAtZero() {
        assertThrows(IllegalArgumentException.class, () -> new Rates.Withholding(Fixtures.CHECKED,
                List.of(new Rates.TaxBracket(100, 0, BigDecimal.ZERO)), 0));
        assertThrows(IllegalArgumentException.class, () -> new Rates.Withholding(Fixtures.CHECKED,
                List.of(), 0));
        assertThrows(IllegalArgumentException.class, () -> new Rates.Withholding(Fixtures.CHECKED, List.of(
                new Rates.TaxBracket(0, 0, BigDecimal.ZERO),
                new Rates.TaxBracket(0, 0, BigDecimal.TEN)), 0));
        assertThrows(IllegalArgumentException.class, () -> new Rates.TaxBracket(0, 0, new BigDecimal("101")));
        assertThrows(IllegalArgumentException.class, () -> new Rates.TaxBracket(0, 0, new BigDecimal("-1")));
    }

    @Test
    void refusesAPhilHealthCeilingBelowItsFloor() {
        assertThrows(IllegalArgumentException.class, () -> new Rates.PhilHealth(Fixtures.CHECKED,
                new BigDecimal("5"), 10_000_000, 1_000_000, new BigDecimal("50")));
    }

    @Test
    void refusesAnImpossibleDailyRateDivisor() {
        assertThrows(IllegalArgumentException.class, () -> new Rates.Factors(0, ContributionHalf.SECOND));
        assertThrows(IllegalArgumentException.class, () -> new Rates.Factors(400, ContributionHalf.SECOND));
        assertThrows(IllegalArgumentException.class, () -> new Rates.Factors(313, null));
    }

    @Test
    void namesTheTablesTheEmployerHasNotCheckedYet() {
        assertTrue(rates.verified());
        assertTrue(rates.unverified().isEmpty());
        Rates unchecked = Fixtures.rates(Fixtures.UNCHECKED, ContributionHalf.SECOND);
        assertFalse(unchecked.verified());
        assertEquals(List.of("SSS", "PhilHealth", "Pag-IBIG", "BIR withholding"), unchecked.unverified());
    }

    @Test
    void splitsAMonthlyContributionAcrossTheTwoCutOffs() {
        assertEquals(999L, ContributionHalf.FIRST.portion(999, Period.Half.FIRST));
        assertEquals(0L, ContributionHalf.FIRST.portion(999, Period.Half.SECOND));
        assertEquals(0L, ContributionHalf.SECOND.portion(999, Period.Half.FIRST));
        assertEquals(999L, ContributionHalf.SECOND.portion(999, Period.Half.SECOND));
        // An odd centavo falls in the second cut-off, so the two halves total the month exactly.
        assertEquals(499L, ContributionHalf.SPLIT.portion(999, Period.Half.FIRST));
        assertEquals(500L, ContributionHalf.SPLIT.portion(999, Period.Half.SECOND));
        assertEquals(ContributionHalf.SECOND, ContributionHalf.parse(""));
        assertEquals(ContributionHalf.SPLIT, ContributionHalf.parse("split"));
        assertThrows(IllegalArgumentException.class, () -> ContributionHalf.parse("THIRD"));
    }
}
