package openmsme.payroll.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import org.junit.jupiter.api.Test;

class ReportsTest {

    private final Rates rates = Fixtures.rates();
    private final Employer employer = new Employer("Sampaguita Bakeshop", "Cebu City", "123-456-789-000",
            "03-1234567-8", "012345678901", "1234-5678-9012");

    private Book bookWithAMonth() {
        Book book = new Book();
        book.setEmployer(employer);
        book.add(Fixtures.employee("", "Maria Santos", 50_000));
        book.add(Fixtures.employee("", "Jun Reyes", 20_000));
        for (Period p : List.of(Period.of(2026, 3, 1), Period.of(2026, 3, 2))) {
            book.run(p).put(new Entry("E1", new BigDecimal("0.5"),
                    List.of(Line.earning("Overtime", 150_000, true),
                            Line.earning("Rice allowance", 200_000, false)),
                    List.of(Line.deduction("SSS salary loan", 120_000)), 0, "night shift"));
            book.run(p).put(Entry.empty("E2"));
            book.run(p).setPayDate(LocalDate.parse("2026-03-31"));
        }
        return book;
    }

    @Test
    void printsAPayslipThatShowsHowTheTaxWasWorkedOut() {
        Book book = bookWithAMonth();
        Payslip s = book.payslip(Period.of(2026, 3, 2), "E1", rates);
        String html = Reports.payslipHtml(s, employer, rates);

        assertTrue(html.startsWith("<!DOCTYPE html>"));
        assertTrue(html.contains("<title>Payslip · Maria Santos"));
        assertTrue(html.contains("Sampaguita Bakeshop"));
        assertTrue(html.contains("Net pay " + Money.format(s.netPay())));
        assertTrue(html.contains("How the tax was worked out"));
        assertTrue(html.contains("Less the employee&#39;s mandatory contributions"));
        assertTrue(html.contains("Semi-monthly withholding bracket"));
        assertTrue(html.contains("SSS salary loan"));
        assertTrue(html.contains("Rice allowance"));
        // Every statutory figure on paper carries the instruction to check it.
        assertTrue(html.contains("Verify against the current circular"));
        assertTrue(html.contains("test fixture"), "the sources on file are printed");
        assertFalse(html.contains("DRAFT"), "the fixture tables are marked verified");
    }

    @Test
    void stampsThePayslipDraftWhileTheRatesAreUnverified() {
        Book book = bookWithAMonth();
        Rates unchecked = Fixtures.rates(Fixtures.UNCHECKED, ContributionHalf.SECOND);
        String html = Reports.payslipHtml(book.payslip(Period.of(2026, 3, 2), "E1", unchecked),
                employer, unchecked);
        assertTrue(html.contains("DRAFT"));
        assertTrue(html.contains("BIR withholding"));
    }

    @Test
    void escapesWhateverTheEmployerTyped() {
        Book book = new Book();
        book.add(new Employee("", "<script>alert(1)</script>", "E&1", "", 2_000_000L, 0, "", "", "", "", true));
        book.run(Period.of(2026, 3, 2)).put(Entry.empty("E1"));
        String html = Reports.payslipHtml(book.payslip(Period.of(2026, 3, 2), "E1", rates),
                Employer.BLANK, rates);
        assertFalse(html.contains("<script>alert"));
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertTrue(html.contains("E&amp;1"));
    }

    @Test
    void writesTheRegisterAsCsvWithOneRowPerEmployeeAndATotal() {
        Book book = bookWithAMonth();
        Register reg = book.register(Period.of(2026, 3, 2), rates);
        String csv = Reports.registerCsv(reg);
        String[] lines = csv.split("\n");

        assertEquals(4, lines.length, "header, two employees, total");
        assertTrue(lines[0].startsWith("employee_number,name,monthly_basic"));
        int columns = lines[0].split(",").length;
        assertTrue(lines[1].contains("Maria Santos"));
        assertTrue(lines[3].contains("TOTAL"));
        // Amounts carry thousands separators, so they must be quoted to stay in one column.
        assertTrue(lines[1].contains("\"" + Money.format(reg.payslips().get(0).netPay()) + "\"")
                || lines[1].endsWith(Money.format(reg.payslips().get(0).netPay())));
        assertEquals(columns, countFields(lines[3]), "the total row has to line up with the header");
    }

    @Test
    void protectsASpreadsheetFromAFormulaTypedIntoAName() {
        assertEquals("'=SUM(A1:A9)", Reports.field("=SUM(A1:A9)"));
        assertEquals("'+1", Reports.field("+1"));
        assertEquals("\"Santos, Maria\"", Reports.field("Santos, Maria"));
        assertEquals("\"say \"\"hi\"\"\"", Reports.field("say \"hi\""));
        assertEquals("", Reports.field(null));
    }

    @Test
    void printsTheMonthlyScheduleWithEveryReportNamed() {
        Book book = bookWithAMonth();
        Remittance rem = book.remittance(YearMonth.of(2026, 3), rates);
        String html = Reports.remittanceHtml(rem, employer, rates);

        assertTrue(html.contains("<title>Remittance schedule · March 2026"));
        assertTrue(html.contains("Contribution collection list (R-3) and Payment Reference Number (PRN)"));
        assertTrue(html.contains("Statement of Premium Account (SPA)"));
        assertTrue(html.contains("eSRS in Virtual Pag-IBIG for Employers"));
        assertTrue(html.contains("Circular No. 499-2026, effective 21 August 2026"));
        assertTrue(html.contains("until about 21 February 2027"));
        assertTrue(html.contains("not a form to hand in"));
        assertFalse(html.contains("formerly"), "SSS and PhilHealth still use the names R-3 and RF-1");
        assertTrue(html.contains("<body class=\"sheet schedule\">"), "the print style that keeps the tax column on the page");
        assertTrue(html.contains("Form 1601-C"));
        assertTrue(html.contains("RA 11199"));
        assertTrue(html.contains("RA 11223"));
        assertTrue(html.contains("RA 9679"));
        assertTrue(html.contains("RA 10963"));
        // No deadline is stated anywhere, because the tool does not know the employer's due date.
        assertTrue(html.contains("Filing deadlines are not in this tool"));
        assertTrue(html.contains("DRAFT"), "neither cut-off is posted");
        assertTrue(html.contains(Money.format(rem.total().sssTotal())));
    }

    @Test
    void writesTheRemittanceScheduleAsCsvThatLinesUp() {
        Book book = bookWithAMonth();
        String csv = Reports.remittanceCsv(book.remittance(YearMonth.of(2026, 3), rates));
        String[] lines = csv.split("\n");
        assertEquals(4, lines.length);
        int columns = lines[0].split(",").length;
        assertEquals(15, columns);
        for (String line : lines) {
            assertEquals(columns, countFields(line), line);
        }
    }

    /** Counts CSV fields the way a spreadsheet does, honouring quotes. */
    private static int countFields(String line) {
        int fields = 1;
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (c == ',' && !quoted) {
                fields++;
            }
        }
        return fields;
    }
}
