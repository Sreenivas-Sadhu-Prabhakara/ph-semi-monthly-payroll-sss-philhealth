package openmsme.payroll.domain;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Everything the tool stores: the employer, the people on payroll, and one run
 * per semi-monthly cut-off. All the rules that span more than one record live
 * here — an employee who appears on a posted payroll cannot be deleted, and the
 * part of a 13th-month payment that is still inside the yearly exclusion
 * depends on what the same employee was already paid earlier in the year.
 */
public final class Book {

    private Employer employer = Employer.BLANK;
    private final Map<String, Employee> employees = new LinkedHashMap<>();
    private final Map<String, Run> runs = new TreeMap<>();
    private int nextId = 1;

    public Employer employer() {
        return employer;
    }

    public void setEmployer(Employer e) {
        this.employer = e;
    }

    public int nextId() {
        return nextId;
    }

    public List<Employee> employees() {
        return new ArrayList<>(employees.values());
    }

    public List<Employee> activeEmployees() {
        List<Employee> out = new ArrayList<>();
        for (Employee e : employees.values()) {
            if (e.active()) {
                out.add(e);
            }
        }
        return out;
    }

    public Employee employee(String id) {
        Employee e = employees.get(id);
        if (e == null) {
            throw new IllegalArgumentException("there is no employee " + id);
        }
        return e;
    }

    public Employee add(Employee employee) {
        Employee withId = employee.withId("E" + nextId++);
        employees.put(withId.id(), withId);
        return withId;
    }

    public void update(String id, Employee employee) {
        employee(id);
        employees.put(id, employee.withId(id));
    }

    /** Removes an employee, unless they are on a payroll that has been posted. */
    public void remove(String id) {
        employee(id);
        for (Run r : runs.values()) {
            if (r.posted() && r.entry(id) != null) {
                throw new IllegalStateException("payroll " + r.period().key()
                        + " was posted with this employee on it; they can be made inactive but not deleted");
            }
        }
        for (Run r : runs.values()) {
            if (!r.posted()) {
                r.remove(id);
            }
        }
        employees.remove(id);
    }

    public List<Run> runs() {
        return new ArrayList<>(runs.values());
    }

    /** The run for a period, created empty the first time it is asked for. */
    public Run run(Period period) {
        return runs.computeIfAbsent(period.key(), k -> new Run(period));
    }

    public Run existingRun(Period period) {
        return runs.get(period.key());
    }

    /**
     * 13th-month pay and other benefits already paid to an employee in earlier
     * periods of the same calendar year.
     */
    public long benefitsYearToDate(String employeeId, Period before) {
        long total = 0;
        for (Run r : runs.values()) {
            if (r.period().month().getYear() != before.month().getYear()
                    || r.period().compareTo(before) >= 0) {
                continue;
            }
            Entry e = r.entry(employeeId);
            if (e != null) {
                total += e.benefits();
            }
        }
        return Money.check(total);
    }

    /** The rates a cut-off is worked out with: a posted one keeps those it was posted with. */
    public Rates ratesFor(Period period, Rates rates) {
        Run run = runs.get(period.key());
        return run == null || run.postedRates() == null ? rates : run.postedRates();
    }

    /** Posted cut-offs saved before the tool kept their salaries and rates. */
    public boolean hasUnfrozenPosted() {
        return runs.values().stream().anyMatch(r -> r.posted() && r.postedRates() == null);
    }

    /** Freezes those cut-offs at the figures they show now. */
    public void freezePosted(Rates rates) {
        for (Run r : runs.values()) {
            if (r.posted() && r.postedRates() == null) {
                r.freeze(register(r.period(), rates).payslips(), rates);
            }
        }
    }

    /** People whose posted pay would come out differently with the salaries, benefits and rates on file now. */
    public List<String> changedSincePosting(Period period, Rates rates) {
        List<String> out = new ArrayList<>();
        Run run = runs.get(period.key());
        if (run == null || run.postedRates() == null) {
            return out;
        }
        for (Payslip was : register(period, rates).payslips()) {
            Payslip now = fromFile(run, was.entry(), rates);
            if (now.netPay() != was.netPay() || now.withholdingTax() != was.withholdingTax()
                    || !now.withheld().equals(was.withheld())) {
                out.add(was.employee().name());
            }
        }
        return out;
    }

    private Payslip fromFile(Run run, Entry entry, Rates rates) {
        return Payslip.of(rates, employee(entry.employeeId()), run.period(), entry,
                benefitsYearToDate(entry.employeeId(), run.period()));
    }

    private Payslip payslip(Run run, Entry entry, Rates rates) {
        Run.PostedPay p = run.postedPay().get(entry.employeeId());
        return p == null ? fromFile(run, entry, rates)
                : Payslip.of(run.postedRates(), employee(entry.employeeId()).withPay(p.monthlyBasicSalary(),
                        p.contributionBase()), run.period(), entry, p.benefitsYearToDate());
    }

    /** Every payslip of one cut-off, in employee order. */
    public Register register(Period period, Rates rates) {
        Run run = runs.get(period.key());
        List<Payslip> slips = new ArrayList<>();
        if (run != null) {
            for (Entry entry : run.entries()) {
                if (employees.containsKey(entry.employeeId())) {
                    slips.add(payslip(run, entry, rates));
                }
            }
        }
        return new Register(period, run == null ? null : run.payDate(), run != null && run.posted(),
                run == null ? null : run.postedOn(), slips);
    }

    public Payslip payslip(Period period, String employeeId, Rates rates) {
        Run run = runs.get(period.key());
        Entry entry = run == null ? null : run.entry(employeeId);
        if (entry == null) {
            throw new IllegalArgumentException("employee " + employeeId + " is not on payroll " + period.key());
        }
        return payslip(run, entry, rates);
    }

    public void post(Period period, Rates rates, LocalDate on) {
        Run run = runs.get(period.key());
        if (run == null) {
            throw new IllegalArgumentException("there is no payroll " + period.key() + " to post");
        }
        run.post(register(period, rates).payslips(), rates, on);
    }

    /**
     * The month's remittance schedule: both cut-offs added together, per
     * employee, for the SSS, PhilHealth and Pag-IBIG reports and for the
     * monthly return of tax withheld.
     */
    public Remittance remittance(YearMonth month, Rates rates) {
        List<Remittance.Row> rows = new ArrayList<>();
        List<Period> periods = List.of(new Period(month, Period.Half.FIRST), new Period(month, Period.Half.SECOND));
        Map<String, Remittance.Row> byEmployee = new LinkedHashMap<>();
        boolean allPosted = true;
        boolean any = false;
        boolean verified = true;
        for (Period p : periods) {
            Run run = runs.get(p.key());
            if (run == null || run.entries().isEmpty()) {
                continue;
            }
            any = true;
            allPosted &= run.posted();
            for (Payslip slip : register(p, rates).payslips()) {
                verified &= !slip.draft();
                Remittance.Row existing = byEmployee.get(slip.employee().id());
                Remittance.Row merged = existing == null
                        ? new Remittance.Row(slip.employee(), slip.monthly().sssMonthlySalaryCredit(), slip.withheld(),
                                slip.withholdingTax(), slip.grossPay(), slip.taxableCompensation())
                        : existing.plus(slip);
                byEmployee.put(slip.employee().id(), merged);
            }
        }
        rows.addAll(byEmployee.values());
        return new Remittance(month, rows, any && allPosted, any ? verified : rates.verified());
    }

    public void restore(Employer employer, List<Employee> loaded, List<Run> loadedRuns, int nextId) {
        this.employer = employer;
        employees.clear();
        for (Employee e : loaded) {
            employees.put(e.id(), e);
        }
        runs.clear();
        for (Run r : loadedRuns) {
            runs.put(r.period().key(), r);
        }
        this.nextId = Math.max(1, nextId);
    }
}
