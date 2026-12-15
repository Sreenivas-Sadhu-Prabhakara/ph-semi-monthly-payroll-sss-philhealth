package openmsme.payroll.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * What the employer enters for one employee in one cut-off, before anything is
 * computed: unpaid days, the earning and deduction lines, and any 13th-month
 * pay or other benefit paid in this period.
 *
 * @param absentDays  unpaid days in this cut-off, to two decimal places so a half day works
 * @param benefits    13th-month pay and other benefits paid in this period; excluded from taxable
 *                    compensation up to the yearly exclusion in the rate file, taxable above it
 */
public record Entry(String employeeId, BigDecimal absentDays, List<Line> earnings, List<Line> deductions,
        long benefits, String note) {

    public Entry {
        employeeId = employeeId == null ? "" : employeeId.trim();
        if (employeeId.isEmpty()) {
            throw new IllegalArgumentException("a payroll entry needs an employee");
        }
        absentDays = days(absentDays);
        earnings = List.copyOf(earnings);
        deductions = List.copyOf(deductions);
        Money.requireNotNegative(benefits, "the 13th-month pay or other benefit");
        note = Employee.text(note, 200);
    }

    public static Entry empty(String employeeId) {
        return new Entry(employeeId, BigDecimal.ZERO, List.of(), List.of(), 0L, "");
    }

    public long taxableEarnings() {
        return total(earnings, true);
    }

    public long nonTaxableEarnings() {
        return total(earnings, false);
    }

    public long otherDeductions() {
        long sum = 0;
        for (Line l : deductions) {
            sum += l.amount();
        }
        return Money.check(sum);
    }

    private static long total(List<Line> lines, boolean taxable) {
        long sum = 0;
        for (Line l : lines) {
            if (l.taxable() == taxable) {
                sum += l.amount();
            }
        }
        return Money.check(sum);
    }

    private static BigDecimal days(BigDecimal value) {
        BigDecimal d = value == null ? BigDecimal.ZERO : value;
        if (d.signum() < 0) {
            throw new IllegalArgumentException("unpaid days cannot be negative");
        }
        if (d.scale() > 2) {
            throw new IllegalArgumentException("unpaid days takes at most two decimal places");
        }
        if (d.compareTo(BigDecimal.valueOf(31)) > 0) {
            throw new IllegalArgumentException("unpaid days cannot be more than 31");
        }
        return d.setScale(2, java.math.RoundingMode.UNNECESSARY);
    }
}
