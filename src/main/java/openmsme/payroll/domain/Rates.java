package openmsme.payroll.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Every statutory figure the tool uses, as read from the rate file. Nothing in
 * this record is a constant in the code: the SSS schedule, the PhilHealth
 * premium rate, floor and ceiling, the Pag-IBIG rates and maximum fund salary
 * and the withholding brackets are all parameters the employer edits.
 *
 * <p>SSS, PhilHealth and HDMF publish a new schedule most years, so a table
 * compiled into a program is wrong within a year of being written. Each table
 * therefore carries a {@link Provenance}: the issuance it came from and whether
 * the employer has checked it against that issuance. Until they have, every
 * payslip and schedule this tool prints is marked a draft.
 */
public record Rates(Sss sss, PhilHealth philHealth, PagIbig pagIbig, Withholding withholding, Factors factors) {

    public Rates {
        if (sss == null || philHealth == null || pagIbig == null || withholding == null || factors == null) {
            throw new IllegalArgumentException("the rate file is missing a section");
        }
    }

    /** True only when the employer has marked every table checked against its issuance. */
    public boolean verified() {
        return sss.provenance().verified() && philHealth.provenance().verified()
                && pagIbig.provenance().verified() && withholding.provenance().verified();
    }

    /** The same rates with another semi-monthly withholding table. */
    public Rates withTaxTable(List<TaxBracket> table) {
        return new Rates(sss, philHealth, pagIbig,
                new Withholding(withholding.provenance(), table, withholding.annualBenefitExclusion()), factors);
    }

    /** The tables still waiting to be checked, named for the warning the tool shows. */
    public List<String> unverified() {
        List<String> out = new ArrayList<>();
        if (!sss.provenance().verified()) {
            out.add("SSS");
        }
        if (!philHealth.provenance().verified()) {
            out.add("PhilHealth");
        }
        if (!pagIbig.provenance().verified()) {
            out.add("Pag-IBIG");
        }
        if (!withholding.provenance().verified()) {
            out.add("BIR withholding");
        }
        return out;
    }

    /**
     * Where a table came from and whether it has been checked.
     *
     * @param verified set by the employer in the rate file once they have read the figures off the issuance
     * @param source   the circular, regulation or law the figures come from
     * @param effective what the employer wrote about when the table applies, free text
     */
    public record Provenance(boolean verified, String source, String effective) {
        public Provenance {
            source = source == null ? "" : source.trim();
            effective = effective == null ? "" : effective.trim();
        }
    }

    /**
     * One row of the SSS contribution schedule, in the shape the schedule is
     * printed: a range of monthly compensation, the monthly salary credit it
     * maps to, and the peso amounts for each column. Amounts are taken from the
     * row rather than recomputed, because the published schedule is the
     * authority on its own rounding.
     *
     * @param toCompensation zero means "and above" — only the last row may be open-ended
     */
    public record SssBracket(long fromCompensation, long toCompensation, long monthlySalaryCredit,
            long employee, long employer, long employerEc,
            long providentEmployee, long providentEmployer) {

        public SssBracket {
            Money.requireNotNegative(fromCompensation, "the compensation range");
            Money.requireNotNegative(toCompensation, "the compensation range");
            Money.requireNotNegative(monthlySalaryCredit, "the monthly salary credit");
            Money.requireNotNegative(employee, "the employee share");
            Money.requireNotNegative(employer, "the employer share");
            Money.requireNotNegative(employerEc, "the EC contribution");
            Money.requireNotNegative(providentEmployee, "the provident employee share");
            Money.requireNotNegative(providentEmployer, "the provident employer share");
            if (toCompensation != 0 && toCompensation < fromCompensation) {
                throw new IllegalArgumentException("an SSS row ends at " + Money.format(toCompensation)
                        + ", below its start " + Money.format(fromCompensation));
            }
        }

        public boolean openEnded() {
            return toCompensation == 0;
        }

        public boolean covers(long compensation) {
            return compensation >= fromCompensation && (openEnded() || compensation <= toCompensation);
        }

        public long employeeTotal() {
            return Money.sum(employee, providentEmployee);
        }

        public long employerTotal() {
            return Money.sum(employer, employerEc, providentEmployer);
        }
    }

    /** The SSS contribution schedule as a list of rows, lowest first. */
    public record Sss(Provenance provenance, List<SssBracket> brackets) {

        public Sss {
            brackets = List.copyOf(brackets);
            if (brackets.isEmpty()) {
                throw new IllegalArgumentException("the SSS schedule has no rows");
            }
            for (int i = 1; i < brackets.size(); i++) {
                if (brackets.get(i).fromCompensation() <= brackets.get(i - 1).fromCompensation()) {
                    throw new IllegalArgumentException("the SSS schedule rows are not in increasing order of compensation");
                }
                if (brackets.get(i - 1).openEnded()) {
                    throw new IllegalArgumentException("only the last SSS row may be open-ended");
                }
            }
        }

        /**
         * The row for a monthly compensation. Compensation below the schedule's
         * floor takes the first row and compensation above its ceiling takes the
         * last, which is how the printed schedule's first and last rows read.
         */
        public SssBracket rowFor(long monthlyCompensation) {
            for (SssBracket b : brackets) {
                if (b.covers(monthlyCompensation)) {
                    return b;
                }
            }
            return monthlyCompensation < brackets.get(0).fromCompensation()
                    ? brackets.get(0)
                    : brackets.get(brackets.size() - 1);
        }
    }

    /**
     * The PhilHealth premium: a rate on monthly basic salary between an income
     * floor and an income ceiling, shared between employee and employer.
     *
     * @param employeeSharePercent the employee's part of the premium, per cent of the premium
     */
    public record PhilHealth(Provenance provenance, BigDecimal premiumRatePercent, long incomeFloor,
            long incomeCeiling, BigDecimal employeeSharePercent) {

        public PhilHealth {
            premiumRatePercent = rate(premiumRatePercent, "the PhilHealth premium rate");
            employeeSharePercent = rate(employeeSharePercent, "the PhilHealth employee share");
            Money.requireNotNegative(incomeFloor, "the PhilHealth income floor");
            Money.requireNotNegative(incomeCeiling, "the PhilHealth income ceiling");
            if (incomeCeiling < incomeFloor) {
                throw new IllegalArgumentException("the PhilHealth income ceiling is below its floor");
            }
        }
    }

    /**
     * The Pag-IBIG membership contribution: one employee rate up to a band
     * ceiling of monthly compensation and another above it, an employer rate,
     * and a maximum fund salary that caps the compensation both rates apply to.
     */
    public record PagIbig(Provenance provenance, long lowerBandCeiling, BigDecimal employeeRateLowerPercent,
            BigDecimal employeeRateUpperPercent, BigDecimal employerRatePercent, long maximumFundSalary) {

        public PagIbig {
            employeeRateLowerPercent = rate(employeeRateLowerPercent, "the Pag-IBIG lower employee rate");
            employeeRateUpperPercent = rate(employeeRateUpperPercent, "the Pag-IBIG upper employee rate");
            employerRatePercent = rate(employerRatePercent, "the Pag-IBIG employer rate");
            Money.requireNotNegative(lowerBandCeiling, "the Pag-IBIG lower band ceiling");
            Money.requireNotNegative(maximumFundSalary, "the Pag-IBIG maximum fund salary");
        }
    }

    /**
     * One bracket of a withholding tax table: tax on compensation over
     * {@code over} is {@code fixedTax} plus {@code ratePercent} of the excess
     * over {@code over}.
     */
    public record TaxBracket(long over, long fixedTax, BigDecimal ratePercent) {

        public TaxBracket {
            Money.requireNotNegative(over, "a withholding bracket floor");
            Money.requireNotNegative(fixedTax, "a withholding bracket fixed tax");
            ratePercent = rate(ratePercent, "a withholding bracket rate");
        }

        public long taxOn(long compensation) {
            return Money.sum(fixedTax, Money.percent(compensation - over, ratePercent));
        }
    }

    /**
     * The withholding tax table for one semi-monthly period, plus the yearly
     * exclusion for 13th-month pay and other benefits.
     *
     * @param annualBenefitExclusion the amount of 13th-month pay and other benefits excluded from
     *                               gross income in a year; the excess is taxable compensation
     */
    public record Withholding(Provenance provenance, List<TaxBracket> semiMonthly, long annualBenefitExclusion) {

        public Withholding {
            semiMonthly = List.copyOf(semiMonthly);
            if (semiMonthly.isEmpty()) {
                throw new IllegalArgumentException("the withholding table has no brackets");
            }
            if (semiMonthly.get(0).over() != 0) {
                throw new IllegalArgumentException("the first withholding bracket must start at zero");
            }
            for (int i = 1; i < semiMonthly.size(); i++) {
                if (semiMonthly.get(i).over() <= semiMonthly.get(i - 1).over()) {
                    throw new IllegalArgumentException("the withholding brackets are not in increasing order");
                }
            }
            Money.requireNotNegative(annualBenefitExclusion, "the benefit exclusion");
        }

        /** The highest bracket whose floor the compensation reaches. */
        public TaxBracket bracketFor(long compensation) {
            TaxBracket found = semiMonthly.get(0);
            for (TaxBracket b : semiMonthly) {
                if (compensation > b.over()) {
                    found = b;
                }
            }
            return found;
        }

        public long taxOn(long compensation) {
            if (compensation <= 0) {
                return 0L;
            }
            return bracketFor(compensation).taxOn(compensation);
        }
    }

    /**
     * The employer's own payroll conventions, not anybody's statute.
     *
     * @param workingDaysPerYear the factor the employer divides yearly pay by to get a daily rate;
     *                           it depends on the company's workweek and paid rest days, so it is
     *                           set here rather than assumed
     * @param contributionHalf   which semi-monthly period carries the month's statutory deductions
     */
    public record Factors(int workingDaysPerYear, ContributionHalf contributionHalf) {

        public Factors {
            if (workingDaysPerYear < 1 || workingDaysPerYear > 366) {
                throw new IllegalArgumentException("the working-days-per-year factor must be 1 to 366, not "
                        + workingDaysPerYear);
            }
            if (contributionHalf == null) {
                throw new IllegalArgumentException("the contribution half must be FIRST, SECOND or SPLIT");
            }
        }
    }

    private static BigDecimal rate(BigDecimal value, String what) {
        if (value == null) {
            throw new IllegalArgumentException(what + " is missing");
        }
        if (value.signum() < 0 || value.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException(what + " must be between 0 and 100 per cent, not " + value.toPlainString());
        }
        return value;
    }
}
