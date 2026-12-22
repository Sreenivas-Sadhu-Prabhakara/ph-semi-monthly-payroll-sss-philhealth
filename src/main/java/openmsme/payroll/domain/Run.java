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
    private List<Rates.TaxBracket> taxTable;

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

    /** The withholding table this posted run keeps although the rate file has moved on; null for the rate file's. */
    public List<Rates.TaxBracket> taxTable() {
        return taxTable;
    }

    public void keepTaxTable(List<Rates.TaxBracket> table) {
        this.taxTable = table;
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
        this.postedOn = on;
    }

    /** Makes the run a draft again, worked out with the tables now in the rate file. */
    public void reopen() {
        this.postedOn = null;
        this.taxTable = null;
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
