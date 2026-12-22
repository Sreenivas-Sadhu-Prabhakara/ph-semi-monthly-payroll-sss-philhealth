package openmsme.payroll.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import org.junit.jupiter.api.Test;

class BookTest {

    private final Rates rates = Fixtures.rates();
    private final LocalDate today = LocalDate.parse("2026-04-01");

    private Book booked() {
        Book book = new Book();
        book.add(Fixtures.employee("", "Maria Santos", 50_000));
        book.add(Fixtures.employee("", "Jun Reyes", 20_000));
        return book;
    }

    @Test
    void numbersEmployeesAsTheyAreAdded() {
        Book book = booked();
        assertEquals(List.of("E1", "E2"), book.employees().stream().map(Employee::id).toList());
        assertEquals(3, book.nextId());
        assertEquals("Maria Santos", book.employee("E1").name());
        assertThrows(IllegalArgumentException.class, () -> book.employee("E9"));
    }

    @Test
    void buildsTheRegisterOfACutOffFromItsEntries() {
        Book book = booked();
        Period p = Period.of(2026, 3, 2);
        book.run(p).put(Entry.empty("E1"));
        book.run(p).put(Entry.empty("E2"));

        Register reg = book.register(p, rates);
        assertEquals(2, reg.payslips().size());
        assertEquals(2_500_000L + 1_000_000L, reg.totalGross());
        assertEquals(reg.payslips().get(0).netPay() + reg.payslips().get(1).netPay(), reg.totalNet());
        // The column totals and the per-employee contributions have to agree.
        assertEquals(reg.totalEmployeeContributions(), reg.totalContributions().employeeTotal());
        assertTrue(reg.draft(), "an unposted register is a draft");
    }

    @Test
    void refusesToPostUntilTheRunIsFitToPost() {
        Book book = booked();
        Period p = Period.of(2026, 3, 2);

        // There is no such payroll at all yet.
        assertThrows(IllegalArgumentException.class, () -> book.post(p, rates, today));
        // Opened, but nobody on it.
        book.run(p);
        assertThrows(IllegalStateException.class, () -> book.post(p, rates, today));

        book.run(p).put(Entry.empty("E1"));
        // No pay date yet.
        assertThrows(IllegalStateException.class, () -> book.post(p, rates, today));

        book.run(p).setPayDate(LocalDate.parse("2026-03-31"));
        // An over-deducted payslip is not payable.
        book.run(p).put(new Entry("E1", BigDecimal.ZERO, List.of(),
                List.of(Line.deduction("Cash advance", 9_000_000L)), 0, ""));
        IllegalStateException over = assertThrows(IllegalStateException.class, () -> book.post(p, rates, today));
        assertTrue(over.getMessage().contains("less than nothing"), over.getMessage());

        book.run(p).put(Entry.empty("E1"));
        book.post(p, rates, today);
        assertTrue(book.register(p, rates).posted());
        assertFalse(book.register(p, rates).draft());
    }

    @Test
    void refusesToPostAPayrollOfRecordOnUnverifiedRateTables() {
        Book book = booked();
        Period p = Period.of(2026, 3, 2);
        book.run(p).put(Entry.empty("E1"));
        book.run(p).setPayDate(LocalDate.parse("2026-03-31"));
        Rates unchecked = Fixtures.rates(Fixtures.UNCHECKED, ContributionHalf.SECOND);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> book.post(p, unchecked, today));
        assertTrue(e.getMessage().contains("not verified"), e.getMessage());
        assertTrue(e.getMessage().contains("SSS"), e.getMessage());
    }

    @Test
    void freezesAPostedRunUntilItIsReopened() {
        Book book = booked();
        Period p = Period.of(2026, 3, 2);
        Run run = book.run(p);
        run.put(Entry.empty("E1"));
        run.setPayDate(LocalDate.parse("2026-03-31"));
        book.post(p, rates, today);

        assertThrows(IllegalStateException.class, () -> run.put(Entry.empty("E2")));
        assertThrows(IllegalStateException.class, () -> run.remove("E1"));
        assertThrows(IllegalStateException.class, () -> run.setPayDate(today));
        assertThrows(IllegalStateException.class, () -> book.post(p, rates, today));

        run.reopen();
        run.put(Entry.empty("E2"));
        assertEquals(2, run.entries().size());
    }

    @Test
    void aPostedCutOffDoesNotFollowALaterRaiseBenefitOrRate() {
        Book book = booked();
        Period november = Period.of(2026, 11, 2);
        book.run(november).put(new Entry("E1", BigDecimal.ZERO, List.of(), List.of(), 7_000_000L, ""));
        book.run(november).put(Entry.empty("E2"));
        book.run(november).setPayDate(LocalDate.parse("2026-11-30"));
        book.post(november, rates, today);
        Payslip posted = book.payslip(november, "E1", rates);
        Remittance month = book.remittance(YearMonth.of(2026, 11), rates);
        assertEquals(List.of(), book.changedSincePosting(november, rates));

        // A rate change, a raise, and a benefit entered late in an earlier month that uses up the exclusion.
        Rates next = Fixtures.rates(Fixtures.UNCHECKED, ContributionHalf.SPLIT);
        assertEquals(posted, book.payslip(november, "E1", next));
        assertEquals(List.of("Maria Santos", "Jun Reyes"), book.changedSincePosting(november, next));
        book.update("E1", Fixtures.employee("", "Maria Santos", 9_000));
        book.run(Period.of(2026, 3, 2)).put(new Entry("E1", BigDecimal.ZERO, List.of(), List.of(), 9_000_000L, ""));
        assertEquals(posted, book.payslip(november, "E1", rates));
        assertEquals(month, book.remittance(YearMonth.of(2026, 11), rates));
        assertEquals(2_500_000L, month.rows().get(0).monthlySalaryCredit());
        assertEquals(List.of("Maria Santos"), book.changedSincePosting(november, rates));

        book.run(november).reopen();
        assertEquals(450_000L, book.payslip(november, "E1", rates).basicPay());
        assertEquals(7_000_000L, book.payslip(november, "E1", rates).taxableBenefits());
        assertEquals(List.of(), book.changedSincePosting(november, rates));
    }

    @Test
    void keepsAnEmployeeWhoIsOnAPostedPayroll() {
        Book book = booked();
        Period p = Period.of(2026, 3, 2);
        book.run(p).put(Entry.empty("E1"));
        book.run(p).setPayDate(LocalDate.parse("2026-03-31"));
        book.post(p, rates, today);

        assertThrows(IllegalStateException.class, () -> book.remove("E1"));
        // Somebody never on a posted payroll can still go.
        book.remove("E2");
        assertEquals(1, book.employees().size());
    }

    @Test
    void countsBenefitsAlreadyPaidEarlierInTheSameYear() {
        Book book = booked();
        Period march = Period.of(2026, 3, 2);
        Period november = Period.of(2026, 11, 2);
        Period lastYear = Period.of(2025, 12, 2);
        book.run(lastYear).put(new Entry("E1", BigDecimal.ZERO, List.of(), List.of(), 5_000_000L, ""));
        book.run(march).put(new Entry("E1", BigDecimal.ZERO, List.of(), List.of(), 3_000_000L, ""));
        book.run(november).put(new Entry("E1", BigDecimal.ZERO, List.of(), List.of(), 7_000_000L, ""));

        // Last year's benefit does not count against this year's exclusion.
        assertEquals(0L, book.benefitsYearToDate("E1", march));
        assertEquals(3_000_000L, book.benefitsYearToDate("E1", november));
        // 30,000.00 used, so 60,000.00 of the 90,000.00 exclusion is left: 10,000.00 becomes taxable.
        assertEquals(1_000_000L, book.payslip(november, "E1", rates).taxableBenefits());
    }

    @Test
    void addsBothCutOffsIntoOneMonthlyRemittanceSchedule() {
        Book book = booked();
        Period h1 = Period.of(2026, 3, 1);
        Period h2 = Period.of(2026, 3, 2);
        for (Period p : List.of(h1, h2)) {
            book.run(p).put(Entry.empty("E1"));
            book.run(p).put(Entry.empty("E2"));
            book.run(p).setPayDate(LocalDate.parse("2026-03-31"));
        }

        Remittance rem = book.remittance(YearMonth.of(2026, 3), rates);
        assertEquals(2, rem.rows().size());
        assertFalse(rem.posted(), "neither cut-off is posted yet");

        // The month's remittance is the month's contribution, once, however it was split.
        Contributions expected = Contributions.of(rates, book.employee("E1").statutoryBase())
                .plus(Contributions.of(rates, book.employee("E2").statutoryBase()));
        assertEquals(expected.employeeTotal(), rem.total().employeeTotal());
        assertEquals(expected.employerTotal(), rem.total().employerTotal());
        assertEquals(book.register(h1, rates).totalTax() + book.register(h2, rates).totalTax(), rem.totalTax());

        book.post(h1, rates, today);
        book.post(h2, rates, today);
        assertTrue(book.remittance(YearMonth.of(2026, 3), rates).posted());
        assertTrue(book.remittance(YearMonth.of(2026, 4), rates).empty());
    }

    @Test
    void splittingTheContributionsDoesNotChangeTheMonthlyRemittance() {
        Rates split = Fixtures.rates(Fixtures.CHECKED, ContributionHalf.SPLIT);
        Book book = booked();
        for (Period p : List.of(Period.of(2026, 3, 1), Period.of(2026, 3, 2))) {
            book.run(p).put(Entry.empty("E1"));
            book.run(p).put(Entry.empty("E2"));
        }
        Remittance whole = book.remittance(YearMonth.of(2026, 3), rates);
        Remittance halved = book.remittance(YearMonth.of(2026, 3), split);
        assertEquals(whole.total().employeeTotal(), halved.total().employeeTotal());
        assertEquals(whole.total().employerTotal(), halved.total().employerTotal());
    }
}
