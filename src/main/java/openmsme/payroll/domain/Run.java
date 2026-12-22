package openmsme.payroll.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The payroll of one semi-monthly cut-off while it is being prepared, and the
 * record of it once posted. Posting is what makes the register and the
 * remittance schedule a record rather than a draft, so a posted run is frozen:
 * its entries cannot be edited and it cannot be posted twice.
 */
public final class Run {

    private final Period period;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private LocalDate payDate;
    private LocalDate postedOn;
    private Rates postedRates;
    private final Map<String, PostedPay> postedPay = new LinkedHashMap<>();

    /** What a posted payslip was worked out from, besides its entry and the rates. */
    public record PostedPay(long monthlyBasicSalary, long contributionBase, long benefitsYearToDate) {
    }

    public Run(Period period) {
        this.period = period;
    }

    public Period period() {
        return period;
    }

    public LocalDate payDate() {
        return payDate;
    }

    public LocalDate postedOn() {
        return postedOn;
    }

    /** The rates this run was posted with; null for a draft, and for one posted before the tool kept them. */
    public Rates postedRates() {
        return postedRates;
    }

    public Map<String, PostedPay> postedPay() {
        return Map.copyOf(postedPay);
    }

    /** Keeps what these payslips were worked out from, so a later raise or rate change leaves them alone. */
    public void freeze(List<Payslip> payslips, Rates rates) {
        Map<String, PostedPay> pay = new LinkedHashMap<>();
        for (Payslip p : payslips) {
            pay.put(p.employee().id(), new PostedPay(p.employee().monthlyBasicSalary(),
                    p.employee().contributionBase(), p.benefitsYearToDate()));
        }
        restoreFrozen(rates, pay);
    }

    public void restoreFrozen(Rates rates, Map<String, PostedPay> pay) {
        this.postedRates = rates;
        postedPay.clear();
        postedPay.putAll(pay);
    }

    public boolean posted() {
        return postedOn != null;
    }

    public List<Entry> entries() {
        return new ArrayList<>(entries.values());
    }

    public Entry entry(String employeeId) {
        return entries.get(employeeId);
    }

    public void setPayDate(LocalDate date) {
        open();
        this.payDate = date;
    }

    /** Adds or replaces one employee's entry. */
    public void put(Entry entry) {
        open();
        entries.put(entry.employeeId(), entry);
    }

    public void remove(String employeeId) {
        open();
        entries.remove(employeeId);
    }

    /**
     * Freezes the run. Refused on an empty run, while the rate tables are still
     * unverified, or while any payslip would pay out less than nothing.
     */
    public void post(List<Payslip> payslips, Rates rates, LocalDate on) {
        open();
        if (entries.isEmpty()) {
            throw new IllegalStateException("there is nobody on this payroll yet");
        }
        if (payDate == null) {
            throw new IllegalStateException("set the pay date before posting");
        }
        if (!rates.verified()) {
            throw new IllegalStateException("the rate tables are not verified yet (" + String.join(", ",
                    rates.unverified()) + "): check each against its current circular and set \"verified\": true"
                    + " in the rate file before posting a payroll of record");
        }
        for (Payslip p : payslips) {
            if (p.overDeducted()) {
                throw new IllegalStateException(p.employee().name() + " would take home less than nothing ("
                        + Money.format(p.netPay()) + "): reduce a deduction before posting");
            }
        }
        freeze(payslips, rates);
        this.postedOn = on;
    }

    /** Makes the run a draft again, worked out with the salaries and rates now on file. */
    public void reopen() {
        this.postedOn = null;
        this.postedRates = null;
        this.postedPay.clear();
    }

    public void restore(List<Entry> loaded, LocalDate payDate, LocalDate postedOn) {
        entries.clear();
        for (Entry e : loaded) {
            entries.put(e.employeeId(), e);
        }
        this.payDate = payDate;
        this.postedOn = postedOn;
    }

    private void open() {
        if (posted()) {
            throw new IllegalStateException("payroll " + period.key() + " was posted on " + postedOn
                    + "; reopen it before changing it");
        }
    }
}
