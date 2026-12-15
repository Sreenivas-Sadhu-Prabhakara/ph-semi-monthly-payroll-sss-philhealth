package openmsme.payroll.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * One employee's pay for one semi-monthly cut-off, with every step shown so the
 * employee can check it: basic pay for the half, unpaid days priced at the
 * daily rate, the earning lines, the statutory contributions that fall in this
 * cut-off, the taxable compensation they leave behind, the withholding tax on
 * it, the other deductions, and the net pay.
 *
 * <p>The order of operations is the one that matters: the employee's mandatory
 * SSS, PhilHealth and Pag-IBIG contributions come out of gross compensation
 * <em>before</em> the withholding table is read, because they are excluded from
 * gross compensation income under Section 32(B) of the National Internal
 * Revenue Code. Getting that order wrong over-withholds from every employee.
 *
 * @param monthly           the whole month's contributions, so the payslip can show the schedule row used
 * @param withheld          the part of them that falls in this cut-off
 * @param taxableBenefits   the part of this period's 13th-month pay and other benefits above the
 *                          yearly exclusion, counting what was already paid earlier in the year
 * @param draft             true while any rate table in the rate file is still unverified
 */
public record Payslip(Period period, Employee employee, Entry entry,
        long dailyRate, long basicPay, long absenceDeduction,
        long taxableEarnings, long nonTaxableEarnings,
        long benefits, long benefitsYearToDate, long taxableBenefits,
        long grossPay, Contributions monthly, Contributions withheld,
        long taxableCompensation, long withholdingTax, long otherDeductions, long netPay,
        boolean draft) {

    /**
     * Computes a payslip.
     *
     * @param benefitsYearToDate 13th-month pay and other benefits already paid to this employee
     *                           earlier in the same calendar year, which is what decides how much of
     *                           this period's benefit is still inside the yearly exclusion
     */
    public static Payslip of(Rates rates, Employee employee, Period period, Entry entry, long benefitsYearToDate) {
        long dailyRate = Money.share(employee.monthlyBasicSalary() * 12L, 1, rates.factors().workingDaysPerYear());
        long basicPay = employee.basicPay(period.half());
        long absence = BigDecimal.valueOf(dailyRate)
                .multiply(entry.absentDays())
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
        absence = Math.min(absence, basicPay);

        long taxableEarnings = entry.taxableEarnings();
        long nonTaxableEarnings = entry.nonTaxableEarnings();

        long exclusion = rates.withholding().annualBenefitExclusion();
        long remainingExclusion = Math.max(0L, exclusion - benefitsYearToDate);
        long taxableBenefits = Math.max(0L, entry.benefits() - remainingExclusion);

        long gross = Money.sum(basicPay, -absence, taxableEarnings, nonTaxableEarnings, entry.benefits());

        Contributions monthly = Contributions.of(rates, employee.statutoryBase());
        Contributions withheld = monthly.portion(rates.factors().contributionHalf(), period.half());

        long taxable = Money.sum(basicPay, -absence, taxableEarnings, taxableBenefits, -withheld.employeeTotal());
        long tax = rates.withholding().taxOn(Math.max(0L, taxable));

        long other = entry.otherDeductions();
        long net = Money.sum(gross, -withheld.employeeTotal(), -tax, -other);

        return new Payslip(period, employee, entry, dailyRate, basicPay, absence,
                taxableEarnings, nonTaxableEarnings,
                entry.benefits(), benefitsYearToDate, taxableBenefits,
                gross, monthly, withheld, taxable, tax, other, net, !rates.verified());
    }

    public long totalDeductions() {
        return Money.sum(withheld.employeeTotal(), withholdingTax, otherDeductions);
    }

    public List<Line> earnings() {
        return entry.earnings();
    }

    public List<Line> deductions() {
        return entry.deductions();
    }

    /** A payslip whose net pay is negative cannot be paid out; the employer has to cut a deduction. */
    public boolean overDeducted() {
        return netPay < 0;
    }
}
