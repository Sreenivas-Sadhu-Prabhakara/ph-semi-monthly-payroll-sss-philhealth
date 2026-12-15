package openmsme.payroll.domain;

/**
 * The three mandatory contributions for one employee for one <em>month</em>,
 * every figure read from the rate file. They are monthly by construction: the
 * schedules are published per month of compensation, not per cut-off, so the
 * tool computes the month and then splits it across the two cut-offs.
 *
 * @param sssMonthlySalaryCredit  the MSC of the row used, carried so a payslip can show which row it was
 * @param sssEmployerEc           the Employees' Compensation contribution, paid by the employer only
 * @param sssProvidentEmployee    the mandatory provident fund share above the regular MSC ceiling
 * @param philHealthPremium       the whole premium, before it is shared
 */
public record Contributions(
        long sssMonthlySalaryCredit, long sssEmployee, long sssEmployer, long sssEmployerEc,
        long sssProvidentEmployee, long sssProvidentEmployer,
        long philHealthPremium, long philHealthEmployee, long philHealthEmployer,
        long pagIbigEmployee, long pagIbigEmployer) {

    public static final Contributions NONE =
            new Contributions(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

    /** Reads all three schedules for a monthly compensation. */
    public static Contributions of(Rates rates, long monthlyCompensation) {
        Money.requireNotNegative(monthlyCompensation, "the monthly compensation");

        Rates.SssBracket row = rates.sss().rowFor(monthlyCompensation);

        Rates.PhilHealth ph = rates.philHealth();
        long base = Money.clamp(monthlyCompensation, ph.incomeFloor(), ph.incomeCeiling());
        long premium = Money.percent(base, ph.premiumRatePercent());
        long phEmployee = Money.percent(premium, ph.employeeSharePercent());

        Rates.PagIbig pi = rates.pagIbig();
        long fundSalary = pi.maximumFundSalary() > 0
                ? Math.min(monthlyCompensation, pi.maximumFundSalary())
                : monthlyCompensation;
        // The band is read on actual monthly compensation; the rate then applies to the capped fund salary.
        boolean lowerBand = monthlyCompensation <= pi.lowerBandCeiling();
        long piEmployee = Money.percent(fundSalary,
                lowerBand ? pi.employeeRateLowerPercent() : pi.employeeRateUpperPercent());
        long piEmployer = Money.percent(fundSalary, pi.employerRatePercent());

        return new Contributions(
                row.monthlySalaryCredit(), row.employee(), row.employer(), row.employerEc(),
                row.providentEmployee(), row.providentEmployer(),
                premium, phEmployee, premium - phEmployee,
                piEmployee, piEmployer);
    }

    /** Everything withheld from the employee in the month. */
    public long employeeTotal() {
        return Money.sum(sssEmployee, sssProvidentEmployee, philHealthEmployee, pagIbigEmployee);
    }

    /** Everything the employer adds on top, including EC. */
    public long employerTotal() {
        return Money.sum(sssEmployer, sssEmployerEc, sssProvidentEmployer, philHealthEmployer, pagIbigEmployer);
    }

    public long sssEmployeeTotal() {
        return Money.sum(sssEmployee, sssProvidentEmployee);
    }

    public long sssEmployerTotal() {
        return Money.sum(sssEmployer, sssEmployerEc, sssProvidentEmployer);
    }

    public long sssTotal() {
        return Money.sum(sssEmployeeTotal(), sssEmployerTotal());
    }

    public long philHealthTotal() {
        return Money.sum(philHealthEmployee, philHealthEmployer);
    }

    public long pagIbigTotal() {
        return Money.sum(pagIbigEmployee, pagIbigEmployer);
    }

    /** The part of each contribution that falls in one cut-off, under the employer's split. */
    public Contributions portion(ContributionHalf split, Period.Half half) {
        return new Contributions(sssMonthlySalaryCredit,
                split.portion(sssEmployee, half), split.portion(sssEmployer, half),
                split.portion(sssEmployerEc, half), split.portion(sssProvidentEmployee, half),
                split.portion(sssProvidentEmployer, half),
                split.portion(philHealthPremium, half), split.portion(philHealthEmployee, half),
                split.portion(philHealthEmployer, half),
                split.portion(pagIbigEmployee, half), split.portion(pagIbigEmployer, half));
    }

    public Contributions plus(Contributions o) {
        return new Contributions(0,
                Money.sum(sssEmployee, o.sssEmployee), Money.sum(sssEmployer, o.sssEmployer),
                Money.sum(sssEmployerEc, o.sssEmployerEc),
                Money.sum(sssProvidentEmployee, o.sssProvidentEmployee),
                Money.sum(sssProvidentEmployer, o.sssProvidentEmployer),
                Money.sum(philHealthPremium, o.philHealthPremium),
                Money.sum(philHealthEmployee, o.philHealthEmployee),
                Money.sum(philHealthEmployer, o.philHealthEmployer),
                Money.sum(pagIbigEmployee, o.pagIbigEmployee), Money.sum(pagIbigEmployer, o.pagIbigEmployer));
    }
}
