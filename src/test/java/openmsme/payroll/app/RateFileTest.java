package openmsme.payroll.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import openmsme.payroll.domain.Employee;
import openmsme.payroll.domain.Entry;
import openmsme.payroll.domain.Line;
import openmsme.payroll.domain.Money;
import openmsme.payroll.domain.Payslip;
import openmsme.payroll.domain.Period;
import openmsme.payroll.domain.Rates;

class RateFileTest {

    @TempDir
    Path dir;

    @Test
    void writesTheStarterFileOnTheFirstRunAndReadsItBack() throws IOException {
        Path file = dir.resolve("payroll-rates.json");
        assertFalse(Files.exists(file));

        Rates rates = RateFile.load(file);
        assertTrue(Files.exists(file), "the starter is written out so the employer has something to edit");

        // Nothing is taken on trust: every section arrives unverified.
        assertFalse(rates.verified());
        assertEquals(4, rates.unverified().size());
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(raw.contains("STARTER FILE, NOT AN OFFICIAL SCHEDULE"));
        assertTrue(raw.contains("\"verified\": false"));
        assertFalse(raw.contains("\"verified\": true"));

        // The starter names the law behind each table rather than inventing a circular number.
        assertTrue(rates.sss().provenance().source().contains("RA 11199"));
        assertTrue(rates.philHealth().provenance().source().contains("RA 11223"));
        assertTrue(rates.pagIbig().provenance().source().contains("RA 9679"));
        assertTrue(rates.withholding().provenance().source().contains("RA 10963"));
        for (Rates.Provenance p : java.util.List.of(rates.sss().provenance(), rates.philHealth().provenance(),
                rates.pagIbig().provenance(), rates.withholding().provenance())) {
            assertTrue(p.source().contains("VERIFY"), p.source());
        }
    }

    @Test
    void theStarterSssScheduleCanBeReadForAnySalary() {
        Rates rates = RateFile.starter();
        assertTrue(rates.sss().brackets().size() > 1);
        // Every row has to be reachable, and nothing may fall between two rows.
        long previousMsc = -1;
        for (long pay = 0; pay <= 60_000_00L; pay += 25_00L) {
            Rates.SssBracket row = rates.sss().rowFor(pay);
            assertTrue(row.monthlySalaryCredit() >= previousMsc, "the schedule must not go backwards at " + pay);
            previousMsc = row.monthlySalaryCredit();
        }
        // The last row is open-ended, so an unusually large salary still has a row.
        assertTrue(rates.sss().brackets().get(rates.sss().brackets().size() - 1).openEnded());
    }

    /**
     * The worked example printed on the explainer page, run against the starter
     * rate file, so the page and the program cannot drift apart.
     */
    @Test
    void reproducesTheWorkedExampleOnTheExplainerPage() {
        Rates rates = RateFile.starter();
        Employee maria = new Employee("E1", "Maria Santos", "EMP-1", "", 5_000_000L, 0, "", "", "", "", true);
        Entry entry = new Entry("E1", new java.math.BigDecimal("0.5"),
                java.util.List.of(Line.earning("Overtime", 150_000L, true)),
                java.util.List.of(Line.deduction("SSS salary loan", 120_000L)), 0L, "");
        Payslip s = Payslip.of(rates, maria, Period.of(2026, 3, 2), entry, 0);

        assertEquals("1,916.93", Money.format(s.dailyRate()));
        assertEquals("25,000.00", Money.format(s.basicPay()));
        assertEquals("958.47", Money.format(s.absenceDeduction()));
        assertEquals("25,541.53", Money.format(s.grossPay()));
        assertEquals("1,000.00", Money.format(s.withheld().sssEmployee()));
        assertEquals("750.00", Money.format(s.withheld().sssProvidentEmployee()));
        assertEquals("1,250.00", Money.format(s.withheld().philHealthEmployee()));
        assertEquals("200.00", Money.format(s.withheld().pagIbigEmployee()));
        assertEquals("22,341.53", Money.format(s.taxableCompensation()));
        assertEquals("2,072.41", Money.format(s.withholdingTax()));
        assertEquals("6,472.41", Money.format(s.totalDeductions()));
        assertEquals("19,069.12", Money.format(s.netPay()));
        assertTrue(s.draft(), "the starter is unverified, so the slip is a draft");

        // The first cut-off carries no contributions at this employer, so it is taxed higher.
        Payslip firstHalf = Payslip.of(rates, maria, Period.of(2026, 3, 1), Entry.empty("E1"), 0);
        assertTrue(firstHalf.withholdingTax() > Payslip.of(rates, maria, Period.of(2026, 3, 2),
                Entry.empty("E1"), 0).withholdingTax());
    }

    @Test
    void refusesARateFileItCannotTrust() throws IOException {
        Path file = dir.resolve("broken.json");

        Files.writeString(file, "{}");
        assertTrue(message(file).contains("no \"sss\" section"), message(file));

        Files.writeString(file, "{\"sss\":{}}");
        assertTrue(message(file).contains("no \"brackets\""), message(file));

        Files.writeString(file, "not json at all");
        assertTrue(message(file).contains("could not be read"));

        String good = Files.readString(copyStarter(dir.resolve("good.json")), StandardCharsets.UTF_8);

        // A row with the wrong number of columns is a silent mis-read if it is let through.
        Files.writeString(file, good.replace("[0, 524999,", "[0,"));
        assertTrue(message(file).contains("needs 8 values"), message(file));

        // A rate outside 0-100 per cent is a typo, not a rate.
        Files.writeString(file, good.replace("\"premiumRatePercent\": \"5.0\"", "\"premiumRatePercent\": \"500\""));
        assertTrue(message(file).contains("0 and 100 per cent"), message(file));

        // Amounts are centavos, so a fractional centavo cannot be meant.
        Files.writeString(file, good.replace("\"incomeFloor\": 1000000", "\"incomeFloor\": 1000000.5"));
        assertTrue(message(file).contains("whole number of centavos"), message(file));

        Files.writeString(file, good.replace("\"workingDaysPerYear\": 313", "\"workingDaysPerYear\": 0"));
        assertTrue(message(file).contains("1 to 366"), message(file));

        Files.writeString(file, good.replace("\"contributionHalf\": \"SECOND\"", "\"contributionHalf\": \"THIRD\""));
        assertTrue(message(file).contains("FIRST, SECOND or SPLIT"), message(file));
    }

    @Test
    void acceptsARateEditedInEitherStyle() throws IOException {
        Path file = copyStarter(dir.resolve("edited.json"));
        String raw = Files.readString(file, StandardCharsets.UTF_8)
                .replace("\"premiumRatePercent\": \"5.0\"", "\"premiumRatePercent\": 4.5")
                .replace("\"verified\": false", "\"verified\": true");
        Files.writeString(file, raw);

        Rates rates = RateFile.load(file);
        assertTrue(rates.verified(), "an employer who has checked every table can say so");
        assertEquals("4.5", rates.philHealth().premiumRatePercent().toPlainString());
    }

    /** The starter file as this tool wrote it before 22 December 2026, with the derived withholding rows. */
    static String oldStarter() throws IOException {
        try (java.io.InputStream in = RateFile.class.getResourceAsStream(RateFile.RESOURCE)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("[1041700, 0,", "[1041667, 0,").replace("[1666700, 93750,", "[1666667, 93750,")
                    .replace("[3333300, 427070,", "[3333333, 427083,").replace("[8333300, 1677070,", "[8333333, 1677083,")
                    .replace("[33333300, 9177070,", "[33333333, 9177083,")
                    .replaceFirst("The brackets below are the semi-monthly rows[^\"]*",
                            "The brackets below were DERIVED by dividing the yearly table by 24.")
                    .replaceFirst("\"1 January 2023 and onwards[^\"]*\"",
                            "\"unknown \u2014 write the issuance and its effectivity here\"");
        }
    }

    /** Annex E of Revenue Regulations No. 11-2018: each printed floor and its prescribed tax. */
    @Test
    void theStarterCarriesTheSemiMonthlyTableTheBirPrints() {
        Rates.Withholding w = RateFile.starter().withholding();
        assertEquals(0, w.taxOn(10_417_00));
        assertEquals(15, w.taxOn(10_418_00));
        assertEquals(937_50, w.taxOn(16_667_00));
        assertEquals(4_270_70, w.taxOn(33_333_00));
        assertEquals(16_770_70, w.taxOn(83_333_00));
        assertEquals(91_770_70, w.taxOn(333_333_00));
        assertEquals(91_770_70 + 35_000_00, w.taxOn(433_333_00));
        assertTrue(w.provenance().effective().startsWith("1 January 2023"));
        assertFalse(RateFile.hasDerivedTable(RateFile.starter()));
    }

    /** The interface and the README say how far out the old rows are. */
    @Test
    void theOldRowsNeverTookLessAndAtMostSevenCentavosMore() throws IOException {
        Rates.Withholding old = RateFile.parse(Json.parseObject(oldStarter())).withholding();
        Rates.Withholding now = RateFile.starter().withholding();
        long most = 0;
        for (long pay = 0; pay <= 500_000_00L; pay += 7) {
            long over = old.taxOn(pay) - now.taxOn(pay);
            assertTrue(over >= 0, "less at " + pay);
            most = Math.max(most, over);
        }
        assertEquals(7, most);
    }

    @Test
    void aPostedCutOffCanCarryEveryFigureOfTheRateFile() {
        Rates starter = RateFile.starter();
        assertEquals(starter, RateFile.parse(Json.parseObject(Json.write(RateFile.toMap(starter)))));
    }

    @Test
    void replacesOnlyTheDerivedTableInASavedRateFile() throws IOException {
        String mine = oldStarter().replace("\"premiumRatePercent\": \"5.0\"", "\"premiumRatePercent\": 4.5")
                .replace("\"verified\": false", "\"verified\": true");
        assertTrue(RateFile.hasDerivedTable(RateFile.parse(Json.parseObject(mine))));

        String out = RateFile.withPrintedTable(mine);
        Rates rates = RateFile.parse(Json.parseObject(out));
        assertEquals(RateFile.starter().withholding().semiMonthly(), rates.withholding().semiMonthly());
        assertTrue(rates.withholding().provenance().effective().startsWith("1 January 2023"));
        assertFalse(out.contains("DERIVED"));
        assertTrue(rates.verified(), "the employer's own marks stay");
        assertEquals("4.5", rates.philHealth().premiumRatePercent().toPlainString());
        assertEquals(mine.lines().count(), out.lines().count());
        assertThrows(IllegalStateException.class, () -> RateFile.withPrintedTable(out), "nothing left to replace");

        // A note the employer wrote is theirs.
        String noted = mine.replaceFirst("Tax = fixedTax[^\"\\\\]*(\\\\.[^\"\\\\]*)*", "checked by Liza");
        assertTrue(RateFile.withPrintedTable(noted).contains("checked by Liza"));
    }

    @Test
    void aTableTheEmployerTypedInIsNotCalledOutOfDate() throws IOException {
        assertFalse(RateFile.hasDerivedTable(RateFile.parse(Json.parseObject(
                oldStarter().replace("[3333333, 427083,", "[3333300, 427070,")))));
    }

    private Path copyStarter(Path to) throws IOException {
        RateFile.writeStarter(to);
        return to;
    }

    private String message(Path file) {
        IOException e = assertThrows(IOException.class, () -> RateFile.load(file));
        return e.getMessage();
    }
}
