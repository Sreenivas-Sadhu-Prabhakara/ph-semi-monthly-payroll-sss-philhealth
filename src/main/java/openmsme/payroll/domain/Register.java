package openmsme.payroll.domain;

import java.time.LocalDate;
import java.util.List;

/** The payroll register of one semi-monthly cut-off: every payslip, and the column totals. */
public record Register(Period period, LocalDate payDate, boolean posted, LocalDate postedOn, List<Payslip> payslips) {

    public Register {
        payslips = List.copyOf(payslips);
    }

    public boolean draft() {
        for (Payslip p : payslips) {
            if (p.draft()) {
                return true;
            }
        }
        return !posted;
    }

    public long totalGross() {
        return sum(Payslip::grossPay);
    }

    public long totalBasic() {
        return sum(Payslip::basicPay);
    }

    public long totalTaxable() {
        return sum(Payslip::taxableCompensation);
    }

    public long totalTax() {
        return sum(Payslip::withholdingTax);
    }

    public long totalOtherDeductions() {
        return sum(Payslip::otherDeductions);
    }

    public long totalNet() {
        return sum(Payslip::netPay);
    }

    public long totalEmployeeContributions() {
        return sum(p -> p.withheld().employeeTotal());
    }

    public long totalEmployerContributions() {
        return sum(p -> p.withheld().employerTotal());
    }

    /** The contributions that fall in this cut-off, added across everybody. */
    public Contributions totalContributions() {
        Contributions total = Contributions.NONE;
        for (Payslip p : payslips) {
            total = total.plus(p.withheld());
        }
        return total;
    }

    public List<String> warnings() {
        List<String> out = new java.util.ArrayList<>();
        for (Payslip p : payslips) {
            if (p.overDeducted()) {
                out.add(p.employee().name() + " would take home " + Money.format(p.netPay())
                        + " — the deductions are more than the pay");
            }
            if (p.employee().monthlyBasicSalary() == 0) {
                out.add(p.employee().name() + " has no monthly basic salary set");
            }
        }
        return out;
    }

    private long sum(java.util.function.ToLongFunction<Payslip> f) {
        long total = 0;
        for (Payslip p : payslips) {
            total += f.applyAsLong(p);
        }
        return Money.check(total);
    }
}
