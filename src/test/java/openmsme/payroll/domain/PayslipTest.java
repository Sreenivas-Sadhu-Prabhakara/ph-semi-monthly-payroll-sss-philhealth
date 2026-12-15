package openmsme.payroll.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

class PayslipTest {

    private final Rates rates = Fixtures.rates();
    private final Employee employee = Fixtures.employee("E1", "Maria Santos", 50_000);
    private final Period second = Period.of(2026, 3, 2);
    private final Period first = Period.of(2026, 3, 1);

    @Test
    void worksOutOneCutOffFromBasicPayToNetPay() {
        Payslip s = Payslip.of(rates, employee, second, Entry.empty("E1"), 0);

        assertEquals(2_500_000L, s.basicPay(), "half of a 50,000.00 monthly salary");
        assertEquals(2_500_000L, s.grossPay());
        // SSS 1,250.00 (with the provident share), PhilHealth 1,250.00, Pag-IBIG 200.00.
        assertEquals(270_000L, s.withheld().employeeTotal());
        assertEquals(2_230_000L, s.taxableCompensation());
        assertEquals(206_417L, s.withholdingTax());
        assertEquals(476_417L, s.totalDeductions());
        assertEquals(2_023_583L, s.netPay());
        assertEquals(2_500_000L - 270_000L - 206_417L, s.netPay());
        assertFalse(s.overDeducted());
    }

    @Test
    void takesTheContributionsOutBeforeReadingTheTaxTable() {
        // The same pay, in the cut-off the contributions do not fall in: more tax, because the
        // contributions are not there to reduce the taxable compensation.
        Payslip withContributions = Payslip.of(rates, employee, second, Entry.empty("E1"), 0);
        Payslip without = Payslip.of(rates, employee, first, Entry.empty("E1"), 0);

        assertEquals(0L, without.withheld().employeeTotal());
        assertEquals(2_500_000L, without.taxableCompensation());
        assertEquals(260_417L, without.withholdingTax());
        assertTrue(without.withholdingTax() > withContributions.withholdingTax(),
                "contributions must come off gross compensation before the table is read");
        // Both cut-offs of the month still carry the same monthly figures on the slip.
        assertEquals(withContributions.monthly().employeeTotal(), without.monthly().employeeTotal());
    }

    @Test
    void pricesUnpaidDaysAtTheDailyRateFromTheEmployersOwnFactor() {
        Employee clerk = Fixtures.employee("E2", "Jun Reyes", 20_000);
        Entry entry = new Entry("E2", new BigDecimal("1.5"), List.of(), List.of(), 0, "");
        Payslip s = Payslip.of(rates, clerk, second, entry, 0);

        assertEquals(76_677L, s.dailyRate(), "20,000.00 x 12 / 313 days");
        assertEquals(115_016L, s.absenceDeduction(), "1.5 days at the daily rate, rounded half up");
        assertEquals(1_000_000L - 115_016L, s.grossPay());
    }

    @Test
    void neverDeductsMoreAbsenceThanThereIsBasicPay() {
        Entry entry = new Entry("E1", new BigDecimal("31"), List.of(), List.of(), 0, "");
        Payslip s = Payslip.of(rates, employee, second, entry, 0);
        assertEquals(s.basicPay(), s.absenceDeduction());
        assertEquals(0L, s.grossPay());
        assertEquals(0L, s.withholdingTax());
    }

    @Test
    void keepsNonTaxableEarningsOutOfTaxableCompensationButInGrossPay() {
        Entry entry = new Entry("E1", BigDecimal.ZERO,
                List.of(Line.earning("Overtime", 100_000, true), Line.earning("Rice allowance", 200_000, false)),
                List.of(), 0, "");
        Payslip s = Payslip.of(rates, employee, second, entry, 0);

        assertEquals(2_500_000L + 100_000L + 200_000L, s.grossPay());
        assertEquals(2_230_000L + 100_000L, s.taxableCompensation());
        assertEquals(100_000L, s.taxableEarnings());
        assertEquals(200_000L, s.nonTaxableEarnings());
    }

    @Test
    void taxesOnlyTheBenefitAboveWhatIsLeftOfTheYearlyExclusion() {
        Entry entry = new Entry("E1", BigDecimal.ZERO, List.of(), List.of(), 2_000_000L, "13th month");

        // Nothing used yet: the whole 20,000.00 is inside the 90,000.00 exclusion.
        Payslip early = Payslip.of(rates, employee, second, entry, 0);
        assertEquals(0L, early.taxableBenefits());
        assertEquals(2_500_000L + 2_000_000L, early.grossPay());
        assertEquals(2_230_000L, early.taxableCompensation());

        // 80,000.00 already paid this year leaves 10,000.00 of room, so half becomes taxable.
        Payslip late = Payslip.of(rates, employee, second, entry, 8_000_000L);
        assertEquals(1_000_000L, late.taxableBenefits());
        assertEquals(2_230_000L + 1_000_000L, late.taxableCompensation());
        assertTrue(late.withholdingTax() > early.withholdingTax());

        // Past the exclusion entirely: all of it is taxable.
        assertEquals(2_000_000L, Payslip.of(rates, employee, second, entry, 9_000_000L).taxableBenefits());
    }

    @Test
    void flagsAPayslipThatWouldPayOutLessThanNothing() {
        Entry entry = new Entry("E1", BigDecimal.ZERO, List.of(),
                List.of(Line.deduction("Cash advance", 3_000_000L)), 0, "");
        Payslip s = Payslip.of(rates, employee, second, entry, 0);
        assertTrue(s.overDeducted());
        assertTrue(s.netPay() < 0);
    }

    @Test
    void marksThePayslipADraftWhileAnyRateTableIsUnverified() {
        assertFalse(Payslip.of(rates, employee, second, Entry.empty("E1"), 0).draft());
        Rates unchecked = Fixtures.rates(Fixtures.UNCHECKED, ContributionHalf.SECOND);
        assertTrue(Payslip.of(unchecked, employee, second, Entry.empty("E1"), 0).draft());
    }

    @Test
    void splitsTheMonthsContributionsWhenTheEmployerSplitsThem() {
        Rates split = Fixtures.rates(Fixtures.CHECKED, ContributionHalf.SPLIT);
        Payslip a = Payslip.of(split, employee, first, Entry.empty("E1"), 0);
        Payslip b = Payslip.of(split, employee, second, Entry.empty("E1"), 0);
        assertEquals(135_000L, a.withheld().employeeTotal());
        assertEquals(135_000L, b.withheld().employeeTotal());
        assertEquals(a.monthly().employeeTotal(),
                a.withheld().employeeTotal() + b.withheld().employeeTotal());
    }

    @Test
    void sharesTheOddCentavoOfAMonthlySalaryBetweenTheTwoCutOffs() {
        Employee odd = new Employee("E3", "Odd Peso", "EMP-3", "", 2_000_001L, 0, "", "", "", "", true);
        assertEquals(1_000_000L, odd.basicPay(Period.Half.FIRST));
        assertEquals(1_000_001L, odd.basicPay(Period.Half.SECOND));
        assertEquals(2_000_001L, odd.basicPay(Period.Half.FIRST) + odd.basicPay(Period.Half.SECOND));
    }
}
