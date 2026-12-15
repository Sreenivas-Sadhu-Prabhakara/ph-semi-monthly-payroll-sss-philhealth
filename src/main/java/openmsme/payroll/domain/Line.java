package openmsme.payroll.domain;

/**
 * One line of a payslip that the employer types in: an earning (overtime, a
 * night-differential amount, a rice or transport allowance, a commission,
 * back pay) or a deduction (an SSS or Pag-IBIG salary loan, a cash advance,
 * a uniform charge).
 *
 * <p>On an earning, {@code taxable} says whether the amount is part of taxable
 * compensation. On a deduction the flag is always false: a non-statutory
 * deduction does not reduce taxable compensation, only take-home pay. The
 * statutory contributions are not lines — they are computed from the tables.
 */
public record Line(String label, long amount, boolean taxable) {

    public Line {
        label = Employee.text(label, 60);
        if (label.isEmpty()) {
            throw new IllegalArgumentException("a payslip line needs a label");
        }
        Money.requireNotNegative(amount, "a payslip line amount");
    }

    public static Line earning(String label, long amount, boolean taxable) {
        return new Line(label, amount, taxable);
    }

    public static Line deduction(String label, long amount) {
        return new Line(label, amount, false);
    }
}
