package openmsme.payroll.domain;

import java.util.List;

/**
 * The printable payslip, the payroll register and the monthly remittance
 * schedule, as HTML to print or CSV to open in a spreadsheet. Pure string
 * building; every value the employer typed is escaped.
 *
 * <p>Each sheet says, in words, that the figures came from the employer's own
 * rate file and must be checked against the current circular, and is stamped
 * DRAFT while any table in that file is still unverified. A payslip that does
 * not say where its numbers came from is a payslip nobody can audit.
 */
public final class Reports {

    /** Shown next to every statutory figure, on screen and on paper. */
    public static final String VERIFY =
            "Verify against the current circular — SSS, PhilHealth and HDMF reissue these yearly.";

    private Reports() {
    }

    // ---------- payslip ----------

    public static String payslipHtml(Payslip s, Employer employer, Rates rates) {
        Employee e = s.employee();
        StringBuilder b = new StringBuilder(8192);
        head(b, "Payslip · " + e.name() + " · " + s.period().label());
        b.append("<body class=\"sheet\">\n<main class=\"wrap\">\n");
        if (s.draft()) {
            b.append("<p class=\"verdict bad\">DRAFT — the rate tables in the rate file are not verified ("
                    ).append(esc(String.join(", ", rates.unverified()))).append("). ").append(esc(VERIFY))
                    .append("</p>\n");
        }
        b.append("<h1>Payslip</h1>\n<table class=\"meta\">\n");
        meta(b, "Employer", employer.displayName() + (employer.tin().isEmpty() ? "" : " · TIN " + employer.tin()));
        meta(b, "Employee", e.name() + (e.employeeNumber().isEmpty() ? "" : " · no. " + e.employeeNumber()));
        meta(b, "Position", e.position());
        meta(b, "Period", s.period().label() + " (" + s.period().key() + ")");
        meta(b, "Monthly basic salary", Money.format(e.monthlyBasicSalary()));
        meta(b, "Daily rate", Money.format(s.dailyRate()) + " — monthly × 12 ÷ "
                + rates.factors().workingDaysPerYear() + " days, the employer's own factor");
        b.append("</table>\n");

        b.append("<h2>Earnings</h2>\n<table class=\"index\">\n<tbody>\n");
        money(b, "Basic pay for this cut-off", s.basicPay());
        if (s.absenceDeduction() > 0) {
            money(b, "Less unpaid days (" + s.entry().absentDays().toPlainString() + " × daily rate)",
                    -s.absenceDeduction());
        }
        for (Line l : s.earnings()) {
            money(b, l.label() + (l.taxable() ? "" : " (non-taxable)"), l.amount());
        }
        if (s.benefits() > 0) {
            money(b, "13th-month pay / other benefits", s.benefits());
        }
        total(b, "Gross pay", s.grossPay());
        b.append("</tbody>\n</table>\n");

        b.append("<h2>Deductions</h2>\n<table class=\"index\">\n<tbody>\n");
        Contributions w = s.withheld();
        money(b, "SSS contribution", w.sssEmployee());
        if (w.sssProvidentEmployee() > 0) {
            money(b, "SSS mandatory provident fund", w.sssProvidentEmployee());
        }
        money(b, "PhilHealth premium", w.philHealthEmployee());
        money(b, "Pag-IBIG contribution", w.pagIbigEmployee());
        money(b, "Withholding tax", s.withholdingTax());
        for (Line l : s.deductions()) {
            money(b, l.label(), l.amount());
        }
        total(b, "Total deductions", s.totalDeductions());
        b.append("</tbody>\n</table>\n");

        b.append("<p class=\"verdict ").append(s.overDeducted() ? "bad" : "ok").append("\">Net pay ")
                .append(Money.format(s.netPay())).append("</p>\n");

        b.append("<h2>How the tax was worked out</h2>\n<table class=\"index\">\n<tbody>\n");
        money(b, "Basic pay less unpaid days", s.basicPay() - s.absenceDeduction());
        money(b, "Taxable earnings", s.taxableEarnings());
        if (s.benefits() > 0) {
            money(b, "Taxable part of 13th-month pay / other benefits (yearly exclusion "
                    + Money.format(rates.withholding().annualBenefitExclusion()) + ", "
                    + Money.format(s.benefitsYearToDate()) + " already used this year)", s.taxableBenefits());
        }
        money(b, "Less the employee's mandatory contributions", -w.employeeTotal());
        total(b, "Taxable compensation for this cut-off", s.taxableCompensation());
        Rates.TaxBracket bracket = rates.withholding().bracketFor(Math.max(0L, s.taxableCompensation()));
        b.append("<tr><th>Semi-monthly withholding bracket</th><td>over ")
                .append(Money.format(bracket.over())).append(" → ").append(Money.format(bracket.fixedTax()))
                .append(" + ").append(bracket.ratePercent().toPlainString())
                .append("% of the excess</td></tr>\n");
        total(b, "Withholding tax", s.withholdingTax());
        b.append("</tbody>\n</table>\n");

        b.append("<h2>Employer's share for the month</h2>\n<table class=\"index\">\n<tbody>\n");
        Contributions m = s.monthly();
        b.append("<tr><th>SSS monthly salary credit used</th><td>").append(Money.format(m.sssMonthlySalaryCredit()))
                .append(" (read on monthly compensation ").append(Money.format(e.statutoryBase())).append(")</td></tr>\n");
        money(b, "SSS employer share (month)", m.sssEmployer());
        money(b, "SSS Employees' Compensation (month)", m.sssEmployerEc());
        if (m.sssProvidentEmployer() > 0) {
            money(b, "SSS provident employer share (month)", m.sssProvidentEmployer());
        }
        money(b, "PhilHealth employer share (month)", m.philHealthEmployer());
        money(b, "Pag-IBIG employer share (month)", m.pagIbigEmployer());
        total(b, "Employer total for the month", m.employerTotal());
        b.append("</tbody>\n</table>\n");

        b.append("<p class=\"legend\">Contributions are monthly amounts; this employer takes ")
                .append(esc(rates.factors().contributionHalf().label()))
                .append(". Sources on file: SSS — ").append(esc(rates.sss().provenance().source()))
                .append("; PhilHealth — ").append(esc(rates.philHealth().provenance().source()))
                .append("; Pag-IBIG — ").append(esc(rates.pagIbig().provenance().source()))
                .append("; withholding — ").append(esc(rates.withholding().provenance().source()))
                .append(". ").append(esc(VERIFY)).append("</p>\n");
        b.append("</main>\n</body>\n</html>\n");
        return b.toString();
    }

    // ---------- payroll register ----------

    public static String registerCsv(Register r) {
        StringBuilder b = new StringBuilder(4096);
        b.append("employee_number,name,monthly_basic,basic_pay,unpaid_days,absence,taxable_earnings,")
                .append("non_taxable_earnings,benefits,gross_pay,sss_employee,sss_provident_employee,")
                .append("philhealth_employee,pagibig_employee,taxable_compensation,withholding_tax,")
                .append("other_deductions,total_deductions,net_pay\n");
        for (Payslip s : r.payslips()) {
            Contributions w = s.withheld();
            csv(b, s.employee().employeeNumber(), s.employee().name(),
                    Money.format(s.employee().monthlyBasicSalary()), Money.format(s.basicPay()),
                    s.entry().absentDays().toPlainString(), Money.format(s.absenceDeduction()),
                    Money.format(s.taxableEarnings()), Money.format(s.nonTaxableEarnings()),
                    Money.format(s.benefits()), Money.format(s.grossPay()),
                    Money.format(w.sssEmployee()), Money.format(w.sssProvidentEmployee()),
                    Money.format(w.philHealthEmployee()), Money.format(w.pagIbigEmployee()),
                    Money.format(s.taxableCompensation()), Money.format(s.withholdingTax()),
                    Money.format(s.otherDeductions()), Money.format(s.totalDeductions()),
                    Money.format(s.netPay()));
        }
        Contributions t = r.totalContributions();
        csv(b, "", "TOTAL", "", Money.format(r.totalBasic()), "", "", "", "", "",
                Money.format(r.totalGross()), Money.format(t.sssEmployee()),
                Money.format(t.sssProvidentEmployee()), Money.format(t.philHealthEmployee()),
                Money.format(t.pagIbigEmployee()), Money.format(r.totalTaxable()),
                Money.format(r.totalTax()), Money.format(r.totalOtherDeductions()), "",
                Money.format(r.totalNet()));
        return b.toString();
    }

    // ---------- monthly remittance schedule ----------

    /**
     * Where the month's figures go, as read on 22 December 2026: each list is made in the agency's own portal.
     *
     * <p>Pag-IBIG: Circular No. 499-2026, effective 21 August 2026, reproduced at
     * https://www.grantthornton.com.ph/technical-alerts/outsourcing-alert/2026/digitalization-of-employer-transactions-and-remittances-through-virtual-pag-ibig-via-the-electronic-submission-of-remittance-schedule-esrs-facility/
     * SSS: Citizen's Charter 2023, services 72 and 73,
     * https://www.sss.gov.ph/wp-content/uploads/2025/03/7.d.-SSS-Citizens-Charter.pdf
     * PhilHealth: Circular No. 027-2015, https://www.philhealth.gov.ph/circulars/2015/circ027-2015.pdf
     * MCRF, and the same steps in 2026: https://sweldoph.com/guides/payroll-remittance-deadlines-2026 (a guide).
     */
    public static final List<String[]> REPORTS = List.of(
            new String[] {"SSS", "Contribution collection list (R-3) and Payment Reference Number (PRN), made in your"
                    + " My.SSS employer account",
                "Social Security Act of 2018 (RA 11199)"},
            new String[] {"PhilHealth", "Statement of Premium Account (SPA) and remittance report (RF-1), made in PhilHealth's EPRS",
                "Universal Health Care Act (RA 11223)"},
            new String[] {"Pag-IBIG (HDMF)", "Remittance schedule (MCRF) sent through eSRS in Virtual Pag-IBIG for Employers",
                "Home Development Mutual Fund Law of 2009 (RA 9679); Pag-IBIG Circular No. 499-2026"},
            new String[] {"BIR", "Form 1601-C monthly remittance return of income taxes withheld on compensation",
                "National Internal Revenue Code, as amended by RA 10963 (TRAIN)"});

    /** Shown under the table above, on screen and on paper. */
    public static final List<String> FILING_NOTES = List.of(
            "This is a schedule for checking, not a form to hand in. Compare these figures with the list each portal"
                    + " makes before you pay.",
            "Pag-IBIG: every employer has to use eSRS under Circular No. 499-2026, effective 21 August 2026. Its"
                    + " branches still take payment over the counter for six months, until about 21 February 2027,"
                    + " unless Pag-IBIG extends this. After that you need a PRN from eSRS before you pay, and earlier"
                    + " due dates apply.",
            "Filing deadlines are not in this tool. Use the due date shown in your own My.SSS, EPRS and Virtual"
                    + " Pag-IBIG accounts.");

    public static String remittanceHtml(Remittance rem, Employer employer, Rates rates) {
        StringBuilder b = new StringBuilder(8192);
        head(b, "Remittance schedule · " + rem.label());
        b.append("<body class=\"sheet schedule\">\n<main class=\"wrap\">\n");
        if (!rem.ratesVerified() || !rem.posted()) {
            b.append("<p class=\"verdict bad\">DRAFT — ");
            if (!rem.ratesVerified()) {
                b.append("the rate tables are not verified (").append(esc(String.join(", ", rates.unverified())))
                        .append("). ");
            }
            if (!rem.posted()) {
                b.append("not every cut-off of this month has been posted. ");
            }
            b.append("</p>\n");
        }
        b.append("<h1>Monthly remittance schedule</h1>\n<table class=\"meta\">\n");
        meta(b, "Employer", employer.displayName());
        meta(b, "TIN", employer.tin());
        meta(b, "SSS employer number", employer.sssEmployerNumber());
        meta(b, "PhilHealth employer number", employer.philHealthEmployerNumber());
        meta(b, "Pag-IBIG employer number", employer.pagIbigEmployerNumber());
        meta(b, "Applicable month", rem.label() + " (both cut-offs)");
        b.append("</table>\n");

        b.append("<h2>Per employee</h2>\n<div class=\"tablewrap\" tabindex=\"0\">\n<table class=\"index\">\n<thead><tr><th>Employee no.</th><th>Name</th>")
                .append("<th>SSS no.</th><th>MSC</th><th>SSS EE</th><th>SSS ER</th><th>EC</th>")
                .append("<th>PhilHealth no.</th><th>PH EE</th><th>PH ER</th>")
                .append("<th>Pag-IBIG no.</th><th>HDMF EE</th><th>HDMF ER</th><th>TIN</th><th>Tax withheld</th>")
                .append("</tr></thead>\n<tbody>\n");
        for (Remittance.Row row : rem.rows()) {
            Employee e = row.employee();
            Contributions c = row.contributions();
            b.append("<tr><td>").append(esc(e.employeeNumber())).append("</td><td>").append(esc(e.name()))
                    .append("</td><td>").append(esc(e.sssNumber()))
                    .append("</td><td>").append(Money.format(row.monthlySalaryCredit()))
                    .append("</td><td>").append(Money.format(c.sssEmployeeTotal()))
                    .append("</td><td>").append(Money.format(Money.sum(c.sssEmployer(), c.sssProvidentEmployer())))
                    .append("</td><td>").append(Money.format(c.sssEmployerEc()))
                    .append("</td><td>").append(esc(e.philHealthNumber()))
                    .append("</td><td>").append(Money.format(c.philHealthEmployee()))
                    .append("</td><td>").append(Money.format(c.philHealthEmployer()))
                    .append("</td><td>").append(esc(e.pagIbigNumber()))
                    .append("</td><td>").append(Money.format(c.pagIbigEmployee()))
                    .append("</td><td>").append(Money.format(c.pagIbigEmployer()))
                    .append("</td><td>").append(esc(e.tin()))
                    .append("</td><td>").append(Money.format(row.taxWithheld())).append("</td></tr>\n");
        }
        Contributions t = rem.total();
        b.append("<tr><th colspan=\"4\">TOTAL</th><th>").append(Money.format(t.sssEmployeeTotal()))
                .append("</th><th>").append(Money.format(Money.sum(t.sssEmployer(), t.sssProvidentEmployer())))
                .append("</th><th>").append(Money.format(t.sssEmployerEc()))
                .append("</th><th></th><th>").append(Money.format(t.philHealthEmployee()))
                .append("</th><th>").append(Money.format(t.philHealthEmployer()))
                .append("</th><th></th><th>").append(Money.format(t.pagIbigEmployee()))
                .append("</th><th>").append(Money.format(t.pagIbigEmployer()))
                .append("</th><th></th><th>").append(Money.format(rem.totalTax())).append("</th></tr>\n");
        b.append("</tbody>\n</table>\n</div>\n");

        b.append("<h2>Where to file</h2>\n<table class=\"index\">\n<thead><tr><th>Agency</th><th>Check against</th>")
                .append("<th>Total to remit</th><th>Authority on file</th></tr></thead>\n<tbody>\n");
        report(b, 0, Money.format(t.sssTotal()));
        report(b, 1, Money.format(t.philHealthTotal()));
        report(b, 2, Money.format(t.pagIbigTotal()));
        report(b, 3, Money.format(rem.totalTax()));
        b.append("</tbody>\n</table>\n");
        b.append("<p class=\"legend\">The amounts above are the employee and employer shares added together. ")
                .append(esc(VERIFY)).append("</p>\n");
        for (String note : FILING_NOTES) {
            b.append("<p class=\"legend\">").append(esc(note)).append("</p>\n");
        }
        b.append("</main>\n</body>\n</html>\n");
        return b.toString();
    }

    public static String remittanceCsv(Remittance rem) {
        StringBuilder b = new StringBuilder(4096);
        b.append("employee_number,name,sss_number,monthly_salary_credit,sss_employee,sss_employer,sss_ec,")
                .append("philhealth_number,philhealth_employee,philhealth_employer,")
                .append("pagibig_number,pagibig_employee,pagibig_employer,tin,tax_withheld\n");
        for (Remittance.Row row : rem.rows()) {
            Employee e = row.employee();
            Contributions c = row.contributions();
            csv(b, e.employeeNumber(), e.name(), e.sssNumber(),
                    Money.format(row.monthlySalaryCredit()),
                    Money.format(c.sssEmployeeTotal()),
                    Money.format(Money.sum(c.sssEmployer(), c.sssProvidentEmployer())),
                    Money.format(c.sssEmployerEc()), e.philHealthNumber(),
                    Money.format(c.philHealthEmployee()), Money.format(c.philHealthEmployer()),
                    e.pagIbigNumber(), Money.format(c.pagIbigEmployee()), Money.format(c.pagIbigEmployer()),
                    e.tin(), Money.format(row.taxWithheld()));
        }
        Contributions t = rem.total();
        csv(b, "", "TOTAL", "", "", Money.format(t.sssEmployeeTotal()),
                Money.format(Money.sum(t.sssEmployer(), t.sssProvidentEmployer())),
                Money.format(t.sssEmployerEc()), "", Money.format(t.philHealthEmployee()),
                Money.format(t.philHealthEmployer()), "", Money.format(t.pagIbigEmployee()),
                Money.format(t.pagIbigEmployer()), "", Money.format(rem.totalTax()));
        return b.toString();
    }

    // ---------- building blocks ----------

    private static void report(StringBuilder b, int i, String amount) {
        String[] r = REPORTS.get(i);
        b.append("<tr><td>").append(esc(r[0])).append("</td><td>").append(esc(r[1]))
                .append("</td><td>").append(amount).append("</td><td>").append(esc(r[2])).append("</td></tr>\n");
    }

    private static void head(StringBuilder b, String title) {
        b.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'self'; ")
                .append("style-src 'self'; script-src 'self'\">\n")
                .append("<title>").append(esc(title)).append("</title>\n")
                .append("<link rel=\"stylesheet\" href=\"/assets/style.css\">\n")
                .append("<link rel=\"stylesheet\" href=\"/assets/accent.css\">\n")
                .append("<link rel=\"stylesheet\" href=\"/assets/app.css\">\n")
                .append("</head>\n");
    }

    private static void meta(StringBuilder b, String label, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        b.append("<tr><th>").append(esc(label)).append("</th><td>").append(esc(value)).append("</td></tr>\n");
    }

    private static void money(StringBuilder b, String label, long amount) {
        b.append("<tr><td>").append(esc(label)).append("</td><td class=\"num\">")
                .append(Money.format(amount)).append("</td></tr>\n");
    }

    private static void total(StringBuilder b, String label, long amount) {
        b.append("<tr><th>").append(esc(label)).append("</th><th class=\"num\">")
                .append(Money.format(amount)).append("</th></tr>\n");
    }

    private static void csv(StringBuilder b, String... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                b.append(',');
            }
            b.append(field(cells[i]));
        }
        b.append('\n');
    }

    /** A leading =, +, - or @ is prefixed with ' so a spreadsheet treats it as text, not a formula. */
    static String field(String s) {
        String v = s == null ? "" : s;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        if (v.contains(",") || v.contains("\"") || v.contains("\n")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '&' -> b.append("&amp;");
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&#39;");
                default -> b.append(ch);
            }
        }
        return b.toString();
    }
}
