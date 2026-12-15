package openmsme.payroll.domain;

import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/**
 * One month of statutory remittances, built by adding both cut-offs together,
 * because the schedules are filed per month even when payroll is semi-monthly.
 *
 * <p>The columns are the ones the four monthly reports ask for:
 * the <strong>SSS contribution collection list (R-3)</strong>,
 * the <strong>PhilHealth employer's remittance report (RF-1)</strong>,
 * the <strong>Pag-IBIG membership contribution remittance form (MCRF)</strong>,
 * and <strong>BIR Form 1601-C</strong>, the monthly remittance return of income
 * taxes withheld on compensation. The tool prints the figures; it does not
 * reproduce any agency's form, and the filing deadline of each is not in the
 * tool because every one of them depends on the employer's own number or group
 * — read it off the current circular.
 *
 * @param posted true only when both cut-offs of the month have been posted
 */
public record Remittance(YearMonth month, List<Row> rows, boolean posted, boolean ratesVerified) {

    public Remittance {
        rows = List.copyOf(rows);
    }

    /**
     * One employee's month.
     *
     * @param contributions the month's contributions as actually deducted across both cut-offs
     * @param taxWithheld   the tax withheld across both cut-offs
     */
    public record Row(Employee employee, Contributions contributions, long taxWithheld,
            long grossPay, long taxableCompensation) {

        Row plus(Payslip slip) {
            return new Row(employee, contributions.plus(slip.withheld()),
                    Money.sum(taxWithheld, slip.withholdingTax()),
                    Money.sum(grossPay, slip.grossPay()),
                    Money.sum(taxableCompensation, slip.taxableCompensation()));
        }
    }

    public String label() {
        return month.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + month.getYear();
    }

    public String key() {
        return String.format("%04d-%02d", month.getYear(), month.getMonthValue());
    }

    public Contributions total() {
        Contributions total = Contributions.NONE;
        for (Row r : rows) {
            total = total.plus(r.contributions());
        }
        return total;
    }

    public long totalTax() {
        long sum = 0;
        for (Row r : rows) {
            sum += r.taxWithheld();
        }
        return Money.check(sum);
    }

    public long totalGross() {
        long sum = 0;
        for (Row r : rows) {
            sum += r.grossPay();
        }
        return Money.check(sum);
    }

    public boolean empty() {
        return rows.isEmpty();
    }
}
