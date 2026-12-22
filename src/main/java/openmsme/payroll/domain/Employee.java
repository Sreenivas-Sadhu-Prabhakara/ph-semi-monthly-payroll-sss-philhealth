package openmsme.payroll.domain;

/**
 * One employee on a semi-monthly salary.
 *
 * @param monthlyBasicSalary the monthly basic salary; half of it is the basic pay of each cut-off
 * @param contributionBase   the monthly compensation the SSS, PhilHealth and Pag-IBIG tables are read
 *                           against; zero means the basic salary. It is a separate field because an
 *                           employer whose regular allowances form part of the contribution base has
 *                           to be able to say so without inflating basic pay
 */
public record Employee(String id, String name, String employeeNumber, String position,
        long monthlyBasicSalary, long contributionBase,
        String sssNumber, String philHealthNumber, String pagIbigNumber, String tin,
        boolean active) {

    public Employee {
        id = id == null ? "" : id.trim();
        name = text(name, 120);
        employeeNumber = text(employeeNumber, 40);
        position = text(position, 80);
        sssNumber = text(sssNumber, 40);
        philHealthNumber = text(philHealthNumber, 40);
        pagIbigNumber = text(pagIbigNumber, 40);
        tin = text(tin, 40);
        if (name.isEmpty()) {
            throw new IllegalArgumentException("an employee needs a name");
        }
        Money.requireNotNegative(monthlyBasicSalary, "the monthly basic salary");
        Money.requireNotNegative(contributionBase, "the contribution base");
    }

    /** The compensation the statutory tables are read against. */
    public long statutoryBase() {
        return contributionBase > 0 ? contributionBase : monthlyBasicSalary;
    }

    /** Basic pay for one cut-off: half the monthly basic salary, the odd centavo in the second. */
    public long basicPay(Period.Half half) {
        long first = monthlyBasicSalary / 2;
        return half == Period.Half.FIRST ? first : monthlyBasicSalary - first;
    }

    /** The same person on the pay a posted cut-off was worked out from. */
    Employee withPay(long basicSalary, long base) {
        return new Employee(id, name, employeeNumber, position, basicSalary, base,
                sssNumber, philHealthNumber, pagIbigNumber, tin, active);
    }

    public Employee withId(String newId) {
        return new Employee(newId, name, employeeNumber, position, monthlyBasicSalary, contributionBase,
                sssNumber, philHealthNumber, pagIbigNumber, tin, active);
    }

    static String text(String s, int max) {
        String t = s == null ? "" : s.trim();
        if (t.length() > max) {
            throw new IllegalArgumentException("\"" + t.substring(0, 20) + "…\" is longer than " + max + " characters");
        }
        return t;
    }
}
