package openmsme.payroll.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ContributionsTest {

    private final Rates rates = Fixtures.rates();

    @Test
    void readsAllThreeSchedulesForAMonthOfCompensation() {
        // 20,000.00 a month lands on the open-ended SSS row, which carries a provident share.
        Contributions c = Contributions.of(rates, 2_000_000L);
        assertEquals(2_500_000L, c.sssMonthlySalaryCredit());
        assertEquals(100_000L, c.sssEmployee());
        assertEquals(25_000L, c.sssProvidentEmployee());
        assertEquals(125_000L, c.sssEmployeeTotal());
        assertEquals(200_000L + 3_000L + 50_000L, c.sssEmployerTotal());

        // PhilHealth: 5% of 20,000.00, half of it on the employee.
        assertEquals(100_000L, c.philHealthPremium());
        assertEquals(50_000L, c.philHealthEmployee());
        assertEquals(50_000L, c.philHealthEmployer());

        // Pag-IBIG: above the lower band, so 2% — but of the capped fund salary of 10,000.00.
        assertEquals(20_000L, c.pagIbigEmployee());
        assertEquals(20_000L, c.pagIbigEmployer());

        assertEquals(125_000L + 50_000L + 20_000L, c.employeeTotal());
    }

    @Test
    void holdsPhilHealthBetweenItsIncomeFloorAndCeiling() {
        // Below the floor the premium is read on the floor, not on the actual pay.
        assertEquals(50_000L, Contributions.of(rates, 500_000L).philHealthPremium());
        // Above the ceiling it is read on the ceiling, so it stops growing.
        assertEquals(500_000L, Contributions.of(rates, 10_000_000L).philHealthPremium());
        assertEquals(500_000L, Contributions.of(rates, 99_000_000L).philHealthPremium());
    }

    @Test
    void readsThePagIbigBandOnPayButAppliesTheRateToTheCappedFundSalary() {
        // Inside the lower band: 1% of 1,200.00.
        assertEquals(1_200L, Contributions.of(rates, 120_000L).pagIbigEmployee());
        // Just above it: the upper rate now, on the actual pay because it is under the cap.
        assertEquals(3_020L, Contributions.of(rates, 151_000L).pagIbigEmployee());
        // Far above: 2% of the 10,000.00 maximum fund salary, not of the pay.
        assertEquals(20_000L, Contributions.of(rates, 9_900_000L).pagIbigEmployee());
    }

    @Test
    void splitsTheMonthAcrossTheCutOffsWithoutLosingACentavo() {
        Contributions month = Contributions.of(rates, 2_000_000L);
        Contributions first = month.portion(ContributionHalf.SPLIT, Period.Half.FIRST);
        Contributions second = month.portion(ContributionHalf.SPLIT, Period.Half.SECOND);
        assertEquals(month.employeeTotal(), first.employeeTotal() + second.employeeTotal());
        assertEquals(month.employerTotal(), first.employerTotal() + second.employerTotal());

        // Taking the whole month in one cut-off leaves the other at nothing.
        assertEquals(0L, month.portion(ContributionHalf.SECOND, Period.Half.FIRST).employeeTotal());
        assertEquals(month.employeeTotal(),
                month.portion(ContributionHalf.SECOND, Period.Half.SECOND).employeeTotal());
    }

    @Test
    void addsUpAcrossEmployees() {
        Contributions a = Contributions.of(rates, 2_000_000L);
        Contributions b = Contributions.of(rates, 500_000L);
        Contributions both = Contributions.NONE.plus(a).plus(b);
        assertEquals(a.employeeTotal() + b.employeeTotal(), both.employeeTotal());
        assertEquals(a.sssTotal() + b.sssTotal(), both.sssTotal());
        assertEquals(a.philHealthTotal() + b.philHealthTotal(), both.philHealthTotal());
        assertEquals(a.pagIbigTotal() + b.pagIbigTotal(), both.pagIbigTotal());
    }

    @Test
    void refusesANegativeCompensation() {
        assertThrows(IllegalArgumentException.class, () -> Contributions.of(rates, -1L));
    }
}
