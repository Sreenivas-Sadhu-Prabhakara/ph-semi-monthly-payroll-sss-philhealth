package openmsme.payroll.app;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import openmsme.payroll.domain.Book;
import openmsme.payroll.domain.Contributions;
import openmsme.payroll.domain.Employee;
import openmsme.payroll.domain.Employer;
import openmsme.payroll.domain.Entry;
import openmsme.payroll.domain.Line;
import openmsme.payroll.domain.Money;
import openmsme.payroll.domain.Payslip;
import openmsme.payroll.domain.Period;
import openmsme.payroll.domain.Rates;
import openmsme.payroll.domain.Register;
import openmsme.payroll.domain.Remittance;
import openmsme.payroll.domain.Reports;
import openmsme.payroll.domain.Run;

/**
 * Converts the domain to and from the plain maps and lists {@link Json} reads
 * and writes. Money crosses this boundary twice: as centavos for arithmetic and
 * as a formatted string for display, never as a floating-point number.
 */
final class Codec {

    static final int FORMAT = 1;

    private Codec() {
    }

    // ---------- the data file ----------

    static Map<String, Object> book(Book book) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", FORMAT);
        m.put("nextId", book.nextId());
        m.put("employer", employer(book.employer()));
        List<Object> people = new ArrayList<>();
        for (Employee e : book.employees()) {
            people.add(employee(e));
        }
        m.put("employees", people);
        List<Object> runs = new ArrayList<>();
        for (Run r : book.runs()) {
            runs.add(run(r));
        }
        m.put("runs", runs);
        return m;
    }

    static Book book(Map<String, Object> m) {
        List<Employee> people = new ArrayList<>();
        for (Object o : list(m, "employees")) {
            people.add(employee(asMap(o)));
        }
        List<Run> runs = new ArrayList<>();
        for (Object o : list(m, "runs")) {
            runs.add(run(asMap(o)));
        }
        Book book = new Book();
        book.restore(employer(asMap(m.getOrDefault("employer", new LinkedHashMap<String, Object>()))),
                people, runs, integer(m, "nextId", 1));
        return book;
    }

    static Map<String, Object> employer(Employer e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", e.name());
        m.put("address", e.address());
        m.put("tin", e.tin());
        m.put("sssEmployerNumber", e.sssEmployerNumber());
        m.put("philHealthEmployerNumber", e.philHealthEmployerNumber());
        m.put("pagIbigEmployerNumber", e.pagIbigEmployerNumber());
        return m;
    }

    static Employer employer(Map<String, Object> m) {
        return new Employer(str(m, "name"), str(m, "address"), str(m, "tin"), str(m, "sssEmployerNumber"),
                str(m, "philHealthEmployerNumber"), str(m, "pagIbigEmployerNumber"));
    }

    static Map<String, Object> employee(Employee e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.id());
        m.put("name", e.name());
        m.put("employeeNumber", e.employeeNumber());
        m.put("position", e.position());
        m.put("monthlyBasicSalary", e.monthlyBasicSalary());
        m.put("contributionBase", e.contributionBase());
        m.put("sssNumber", e.sssNumber());
        m.put("philHealthNumber", e.philHealthNumber());
        m.put("pagIbigNumber", e.pagIbigNumber());
        m.put("tin", e.tin());
        m.put("active", e.active());
        return m;
    }

    static Employee employee(Map<String, Object> m) {
        return new Employee(str(m, "id"), str(m, "name"), str(m, "employeeNumber"), str(m, "position"),
                centavos(m, "monthlyBasicSalary"), centavos(m, "contributionBase"),
                str(m, "sssNumber"), str(m, "philHealthNumber"), str(m, "pagIbigNumber"), str(m, "tin"),
                !m.containsKey("active") || bool(m, "active"));
    }

    /** Reads an employee from an API request, where money arrives as typed text. */
    static Employee employeeFromRequest(Map<String, Object> m, String id) {
        return new Employee(id, str(m, "name"), str(m, "employeeNumber"), str(m, "position"),
                Money.parse(str(m, "monthlyBasicSalary")), Money.parse(str(m, "contributionBase")),
                str(m, "sssNumber"), str(m, "philHealthNumber"), str(m, "pagIbigNumber"), str(m, "tin"),
                !m.containsKey("active") || bool(m, "active"));
    }

    static Map<String, Object> run(Run r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("period", r.period().key());
        m.put("payDate", r.payDate() == null ? "" : r.payDate().toString());
        m.put("postedOn", r.postedOn() == null ? "" : r.postedOn().toString());
        List<Object> entries = new ArrayList<>();
        for (Entry e : r.entries()) {
            entries.add(entry(e));
        }
        m.put("entries", entries);
        if (r.postedRates() != null) {
            Map<String, Object> pay = new LinkedHashMap<>();
            r.postedPay().forEach((id, p) -> pay.put(id, List.of(p.monthlyBasicSalary(), p.contributionBase(),
                    p.benefitsYearToDate())));
            m.put("postedPay", pay);
            m.put("postedRates", RateFile.toMap(r.postedRates()));
        }
        return m;
    }

    static Run run(Map<String, Object> m) {
        Run r = new Run(Period.parse(str(m, "period")));
        List<Entry> entries = new ArrayList<>();
        for (Object o : list(m, "entries")) {
            entries.add(entry(asMap(o)));
        }
        r.restore(entries, date(m, "payDate"), date(m, "postedOn"));
        if (m.containsKey("postedRates")) {
            Map<String, Run.PostedPay> pay = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : asMap(m.get("postedPay")).entrySet()) {
                long[] c = RateFile.cells(e.getValue(), 3, "the posted pay of " + e.getKey());
                pay.put(e.getKey(), new Run.PostedPay(c[0], c[1], c[2]));
            }
            r.restoreFrozen(RateFile.parse(asMap(m.get("postedRates"))), pay);
        }
        return r;
    }

    static Map<String, Object> entry(Entry e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("employeeId", e.employeeId());
        m.put("absentDays", e.absentDays().toPlainString());
        m.put("benefits", e.benefits());
        m.put("note", e.note());
        m.put("earnings", lines(e.earnings()));
        m.put("deductions", lines(e.deductions()));
        return m;
    }

    static Entry entry(Map<String, Object> m) {
        return new Entry(str(m, "employeeId"), days(m), linesOf(m, "earnings", false),
                linesOf(m, "deductions", true), centavos(m, "benefits"), str(m, "note"));
    }

    /** Reads an entry from an API request, where money and days arrive as typed text. */
    static Entry entryFromRequest(Map<String, Object> m, String employeeId) {
        return new Entry(employeeId, days(m), linesFromRequest(m, "earnings", false),
                linesFromRequest(m, "deductions", true), Money.parse(str(m, "benefits")), str(m, "note"));
    }

    private static BigDecimal days(Map<String, Object> m) {
        String s = str(m, "absentDays").trim();
        if (s.isEmpty()) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("unpaid days \"" + s + "\" is not a number");
        }
    }

    private static List<Object> lines(List<Line> lines) {
        List<Object> out = new ArrayList<>();
        for (Line l : lines) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", l.label());
            m.put("amount", l.amount());
            m.put("taxable", l.taxable());
            out.add(m);
        }
        return out;
    }

    /** The same lines for the interface, with the amount already formatted for an input box. */
    private static List<Object> linesView(List<Line> lines) {
        List<Object> out = new ArrayList<>();
        for (Line l : lines) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", l.label());
            m.put("amountText", Money.format(l.amount()));
            m.put("taxable", l.taxable());
            out.add(m);
        }
        return out;
    }

    private static List<Line> linesOf(Map<String, Object> m, String key, boolean deduction) {
        List<Line> out = new ArrayList<>();
        for (Object o : list(m, key)) {
            Map<String, Object> lm = asMap(o);
            out.add(new Line(str(lm, "label"), centavos(lm, "amount"), !deduction && bool(lm, "taxable")));
        }
        return out;
    }

    private static List<Line> linesFromRequest(Map<String, Object> m, String key, boolean deduction) {
        List<Line> out = new ArrayList<>();
        for (Object o : list(m, key)) {
            Map<String, Object> lm = asMap(o);
            out.add(new Line(str(lm, "label"), Money.parse(str(lm, "amount")),
                    !deduction && bool(lm, "taxable")));
        }
        return out;
    }

    // ---------- API views ----------

    static Map<String, Object> ratesView(Rates r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("verified", r.verified());
        m.put("unverified", new ArrayList<Object>(r.unverified()));
        m.put("verifyNotice", Reports.VERIFY);
        m.put("sss", provenance(r.sss().provenance(), "rows", r.sss().brackets().size()));
        Map<String, Object> ph = provenance(r.philHealth().provenance(), "premiumRatePercent",
                r.philHealth().premiumRatePercent().toPlainString());
        ph.put("incomeFloor", Money.format(r.philHealth().incomeFloor()));
        ph.put("incomeCeiling", Money.format(r.philHealth().incomeCeiling()));
        ph.put("employeeSharePercent", r.philHealth().employeeSharePercent().toPlainString());
        m.put("philHealth", ph);
        Map<String, Object> pi = provenance(r.pagIbig().provenance(), "employerRatePercent",
                r.pagIbig().employerRatePercent().toPlainString());
        pi.put("lowerBandCeiling", Money.format(r.pagIbig().lowerBandCeiling()));
        pi.put("employeeRateLowerPercent", r.pagIbig().employeeRateLowerPercent().toPlainString());
        pi.put("employeeRateUpperPercent", r.pagIbig().employeeRateUpperPercent().toPlainString());
        pi.put("maximumFundSalary", Money.format(r.pagIbig().maximumFundSalary()));
        m.put("pagIbig", pi);
        Map<String, Object> wt = provenance(r.withholding().provenance(), "brackets",
                r.withholding().semiMonthly().size());
        wt.put("annualBenefitExclusion", Money.format(r.withholding().annualBenefitExclusion()));
        wt.put("table", taxTableView(r));
        if (RateFile.hasDerivedTable(r)) {
            wt.put("printedTable", taxTableView(RateFile.starter()));
        }
        m.put("withholding", wt);
        m.put("workingDaysPerYear", r.factors().workingDaysPerYear());
        m.put("contributionHalf", r.factors().contributionHalf().name());
        m.put("contributionHalfLabel", r.factors().contributionHalf().label());
        List<Object> reports = new ArrayList<>();
        for (String[] rep : Reports.REPORTS) {
            reports.add(Map.of("agency", rep[0], "report", rep[1], "authority", rep[2]));
        }
        m.put("reports", reports);
        return m;
    }

    private static List<Object> taxTableView(Rates r) {
        List<Object> brackets = new ArrayList<>();
        for (Rates.TaxBracket b : r.withholding().semiMonthly()) {
            brackets.add(Map.of("over", Money.format(b.over()), "fixedTax", Money.format(b.fixedTax()),
                    "ratePercent", b.ratePercent().toPlainString()));
        }
        return brackets;
    }

    private static Map<String, Object> provenance(Rates.Provenance p, String extraKey, Object extraValue) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("verified", p.verified());
        m.put("source", p.source());
        m.put("effective", p.effective());
        m.put(extraKey, extraValue instanceof Integer i ? i : String.valueOf(extraValue));
        return m;
    }

    static Map<String, Object> payslipView(Payslip s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("employeeId", s.employee().id());
        m.put("name", s.employee().name());
        m.put("employeeNumber", s.employee().employeeNumber());
        m.put("period", s.period().key());
        m.put("draft", s.draft());
        m.put("overDeducted", s.overDeducted());
        m.put("dailyRate", Money.format(s.dailyRate()));
        m.put("basicPay", Money.format(s.basicPay()));
        m.put("absentDays", s.entry().absentDays().toPlainString());
        m.put("absenceDeduction", Money.format(s.absenceDeduction()));
        m.put("taxableEarnings", Money.format(s.taxableEarnings()));
        m.put("nonTaxableEarnings", Money.format(s.nonTaxableEarnings()));
        m.put("otherEarnings",
                Money.format(Money.sum(s.taxableEarnings(), s.nonTaxableEarnings(), s.benefits())));
        m.put("benefits", Money.format(s.benefits()));
        m.put("benefitsYearToDate", Money.format(s.benefitsYearToDate()));
        m.put("taxableBenefits", Money.format(s.taxableBenefits()));
        m.put("grossPay", Money.format(s.grossPay()));
        m.put("taxableCompensation", Money.format(s.taxableCompensation()));
        m.put("withholdingTax", Money.format(s.withholdingTax()));
        m.put("otherDeductions", Money.format(s.otherDeductions()));
        m.put("totalDeductions", Money.format(s.totalDeductions()));
        m.put("netPay", Money.format(s.netPay()));
        m.put("withheld", contributions(s.withheld()));
        m.put("monthly", contributions(s.monthly()));
        m.put("monthlySalaryCredit", Money.format(s.monthly().sssMonthlySalaryCredit()));
        m.put("statutoryBase", Money.format(s.employee().statutoryBase()));
        m.put("earnings", linesView(s.earnings()));
        m.put("deductions", linesView(s.deductions()));
        m.put("note", s.entry().note());
        return m;
    }

    static Map<String, Object> contributions(Contributions c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sssEmployee", Money.format(c.sssEmployee()));
        m.put("sssEmployer", Money.format(c.sssEmployer()));
        m.put("sssEmployerEc", Money.format(c.sssEmployerEc()));
        m.put("sssProvidentEmployee", Money.format(c.sssProvidentEmployee()));
        m.put("sssProvidentEmployer", Money.format(c.sssProvidentEmployer()));
        m.put("philHealthEmployee", Money.format(c.philHealthEmployee()));
        m.put("philHealthEmployer", Money.format(c.philHealthEmployer()));
        m.put("pagIbigEmployee", Money.format(c.pagIbigEmployee()));
        m.put("pagIbigEmployer", Money.format(c.pagIbigEmployer()));
        m.put("sssEmployeeTotal", Money.format(c.sssEmployeeTotal()));
        m.put("sssEmployerTotal", Money.format(c.sssEmployerTotal()));
        m.put("employeeTotal", Money.format(c.employeeTotal()));
        m.put("employerTotal", Money.format(c.employerTotal()));
        m.put("bothTotal", Money.format(Money.sum(c.employeeTotal(), c.employerTotal())));
        return m;
    }

    /**
     * @param rates   the rates this cut-off is worked out with
     * @param changed who would be paid differently if this posted cut-off were reopened now
     */
    static Map<String, Object> registerView(Register r, Run run, Rates rates, List<String> changed) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("period", r.period().key());
        m.put("label", r.period().label());
        m.put("payDate", r.payDate() == null ? "" : r.payDate().toString());
        m.put("posted", r.posted());
        m.put("postedOn", r.postedOn() == null ? "" : r.postedOn().toString());
        m.put("draft", r.draft());
        List<Object> slips = new ArrayList<>();
        for (Payslip s : r.payslips()) {
            slips.add(payslipView(s));
        }
        m.put("payslips", slips);
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("gross", Money.format(r.totalGross()));
        totals.put("basic", Money.format(r.totalBasic()));
        totals.put("taxable", Money.format(r.totalTaxable()));
        totals.put("tax", Money.format(r.totalTax()));
        totals.put("employeeContributions", Money.format(r.totalEmployeeContributions()));
        totals.put("employerContributions", Money.format(r.totalEmployerContributions()));
        totals.put("otherDeductions", Money.format(r.totalOtherDeductions()));
        totals.put("net", Money.format(r.totalNet()));
        m.put("totals", totals);
        m.put("contributions", contributions(r.totalContributions()));
        List<Object> warnings = new ArrayList<>(r.warnings());
        LocalDate paid = r.payDate() == null ? r.period().month().atDay(1) : r.payDate();
        if (!r.payslips().isEmpty() && RateFile.taxTableIsLaterThan(paid, rates)) {
            warnings.add("The withholding table used here is the BIR's for pay from 1 January 2023, and this cut-off is"
                    + " earlier. Type the older table into the rate file before you rely on the tax.");
        }
        if (!changed.isEmpty()) {
            warnings.add("This cut-off keeps the figures it was posted with. A salary, an earlier 13th-month payment or"
                    + " the rate file has changed since then. If you reopen it, pay is worked out again and comes out"
                    + " differently for: " + String.join(", ", changed) + ".");
        }
        m.put("warnings", warnings);
        m.put("entryCount", run == null ? 0 : run.entries().size());
        return m;
    }

    static Map<String, Object> remittanceView(Remittance rem) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("month", rem.key());
        m.put("label", rem.label());
        m.put("posted", rem.posted());
        m.put("ratesVerified", rem.ratesVerified());
        List<Object> rows = new ArrayList<>();
        for (Remittance.Row row : rem.rows()) {
            Map<String, Object> rm = new LinkedHashMap<>();
            rm.put("name", row.employee().name());
            rm.put("employeeNumber", row.employee().employeeNumber());
            rm.put("sssNumber", row.employee().sssNumber());
            rm.put("philHealthNumber", row.employee().philHealthNumber());
            rm.put("pagIbigNumber", row.employee().pagIbigNumber());
            rm.put("tin", row.employee().tin());
            rm.put("monthlySalaryCredit", Money.format(row.monthlySalaryCredit()));
            rm.put("contributions", contributions(row.contributions()));
            rm.put("taxWithheld", Money.format(row.taxWithheld()));
            rm.put("grossPay", Money.format(row.grossPay()));
            rows.add(rm);
        }
        m.put("rows", rows);
        m.put("total", contributions(rem.total()));
        m.put("totalTax", Money.format(rem.totalTax()));
        m.put("empty", rem.empty());
        m.put("totalGross", Money.format(rem.totalGross()));
        Contributions t = rem.total();
        List<Object> filings = new ArrayList<>();
        long[] amounts = {t.sssTotal(), t.philHealthTotal(), t.pagIbigTotal(), rem.totalTax()};
        for (int i = 0; i < Reports.REPORTS.size(); i++) {
            String[] rep = Reports.REPORTS.get(i);
            filings.add(Map.of("agency", rep[0], "report", rep[1], "authority", rep[2],
                    "amount", Money.format(amounts[i])));
        }
        m.put("filings", filings);
        m.put("filingNotes", new ArrayList<Object>(Reports.FILING_NOTES));
        return m;
    }

    // ---------- field helpers ----------

    @SuppressWarnings("unchecked")
    static Map<String, Object> asMap(Object o) {
        if (o instanceof Map) {
            return (Map<String, Object>) o;
        }
        throw new IllegalArgumentException("expected a JSON object");
    }

    static List<Object> list(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) {
            return List.of();
        }
        if (v instanceof List<?> l) {
            return new ArrayList<>(l);
        }
        throw new IllegalArgumentException(k + " must be a list");
    }

    static String str(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) {
            return "";
        }
        if (v instanceof String s) {
            return s;
        }
        if (v instanceof BigDecimal || v instanceof Boolean) {
            return v.toString();
        }
        throw new IllegalArgumentException(k + " must be text");
    }

    static boolean bool(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) {
            return false;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        if (v instanceof String s) {
            return "true".equalsIgnoreCase(s.trim());
        }
        throw new IllegalArgumentException(k + " must be true or false");
    }

    /** A whole number of centavos, as stored in the data file and the rate file. */
    static long centavos(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null || (v instanceof String s && s.isBlank())) {
            return 0L;
        }
        if (v instanceof BigDecimal d) {
            try {
                return Money.check(d.longValueExact());
            } catch (ArithmeticException e) {
                throw new IllegalArgumentException(k + " must be a whole number of centavos, not "
                        + d.toPlainString());
            }
        }
        if (v instanceof String s) {
            return Money.parse(s);
        }
        throw new IllegalArgumentException(k + " must be an amount in centavos");
    }

    static int integer(Map<String, Object> m, String k, int fallback) {
        Object v = m.get(k);
        if (v == null || (v instanceof String s && s.isBlank())) {
            return fallback;
        }
        try {
            if (v instanceof BigDecimal d) {
                return d.intValueExact();
            }
            if (v instanceof String s) {
                return Integer.parseInt(s.trim());
            }
        } catch (ArithmeticException | NumberFormatException e) {
            // fall through to the error below
        }
        throw new IllegalArgumentException(k + " must be a whole number");
    }

    static LocalDate date(Map<String, Object> m, String k) {
        String s = str(m, k).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(k + " \"" + s + "\" is not a date (use YYYY-MM-DD)");
        }
    }
}
