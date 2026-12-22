package openmsme.payroll.app;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import openmsme.payroll.domain.ContributionHalf;
import openmsme.payroll.domain.Rates;

/**
 * Reads the rate file — the one place every statutory figure lives. Nothing
 * here falls back to a figure compiled into the program: a missing or malformed
 * section is an error the employer has to fix in the file, because a payroll run
 * on a silently assumed rate is worse than one that will not start.
 *
 * <p>On the first run, when the file is not there, the starter file bundled with
 * the jar is written out so the employer has the structure to edit. Every
 * section of it arrives with {@code "verified": false}.
 */
final class RateFile {

    static final String RESOURCE = "/payroll-rates.json";

    /**
     * The semi-monthly rows earlier versions of the starter file carried: the
     * yearly table divided by 24, not the rows the BIR prints. Kept only to
     * recognise a saved rate file that still has them.
     */
    private static final List<Rates.TaxBracket> DERIVED_TABLE = List.of(
            new Rates.TaxBracket(0, 0, BigDecimal.ZERO),
            new Rates.TaxBracket(1_041_667, 0, BigDecimal.valueOf(15)),
            new Rates.TaxBracket(1_666_667, 93_750, BigDecimal.valueOf(20)),
            new Rates.TaxBracket(3_333_333, 427_083, BigDecimal.valueOf(25)),
            new Rates.TaxBracket(8_333_333, 1_677_083, BigDecimal.valueOf(30)),
            new Rates.TaxBracket(33_333_333, 9_177_083, BigDecimal.valueOf(35)));

    private static final Pattern TABLE = Pattern.compile(
            "\"semiMonthly\"\\s*:\\s*\\[(?:\\s*\\[[^\\[\\]]*\\]\\s*,?)*\\s*\\]");
    /** The starter's own words about the derived rows; anything the employer wrote instead does not match. */
    private static final Pattern DERIVED_NOTE = Pattern.compile(
            "\"note\"\\s*:\\s*\"Tax = fixedTax(?:[^\"\\\\]|\\\\.)*DERIVED(?:[^\"\\\\]|\\\\.)*\"");
    private static final Pattern DERIVED_EFFECTIVE = Pattern.compile(
            "\"effective\"\\s*:\\s*\"unknown[^\"]*write the issuance and its effectivity here\"");

    private RateFile() {
    }

    /** Writes the starter file if {@code path} does not exist, then reads it. */
    static Rates load(Path path) throws IOException {
        Path abs = path.toAbsolutePath().normalize();
        if (!Files.exists(abs)) {
            writeStarter(abs);
        }
        String raw = Files.readString(abs, StandardCharsets.UTF_8);
        try {
            return parse(Json.parseObject(raw));
        } catch (IllegalArgumentException e) {
            throw new IOException("the rate file " + abs + " could not be read: " + e.getMessage(), e);
        }
    }

    static void writeStarter(Path path) throws IOException {
        try (InputStream in = RateFile.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("the bundled starter rate file is missing from the jar");
            }
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            Files.write(path, in.readAllBytes());
        }
    }

    /** The bundled starter, for tests and for a "show me the defaults" read. */
    static Rates starter() {
        return parse(Json.parseObject(starterText()));
    }

    private static String starterText() {
        try (InputStream in = RateFile.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("the bundled starter rate file is missing from the jar");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("the bundled starter rate file could not be read", e);
        }
    }

    /** True while the withholding table is the derived one an earlier starter file shipped with. */
    static boolean hasDerivedTable(Rates rates) {
        List<Rates.TaxBracket> table = rates.withholding().semiMonthly();
        if (table.size() != DERIVED_TABLE.size()) {
            return false;
        }
        for (int i = 0; i < table.size(); i++) {
            Rates.TaxBracket a = table.get(i);
            Rates.TaxBracket b = DERIVED_TABLE.get(i);
            if (a.over() != b.over() || a.fixedTax() != b.fixedTax()
                    || a.ratePercent().compareTo(b.ratePercent()) != 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * The text of a rate file with the derived rows replaced by the printed ones
     * from the starter. Edits the text rather than writing the file afresh, so
     * everything else the employer has in it stays exactly as it was.
     */
    static String withPrintedTable(String raw) {
        if (!hasDerivedTable(parse(Json.parseObject(raw)))) {
            throw new IllegalStateException("the withholding table in the rate file has been changed since the tool"
                    + " started: restart the tool to use it");
        }
        String starter = starterText();
        Map<String, Object> printed = section(Json.parseObject(starter), "withholding");
        Matcher rows = TABLE.matcher(starter);
        if (!rows.find()) {
            throw new IllegalStateException("the bundled starter rate file has no withholding table");
        }
        String out = TABLE.matcher(raw).replaceFirst(Matcher.quoteReplacement(rows.group()));
        out = DERIVED_NOTE.matcher(out).replaceFirst(
                Matcher.quoteReplacement("\"note\": " + Json.write(printed.get("note"))));
        out = DERIVED_EFFECTIVE.matcher(out).replaceFirst(
                Matcher.quoteReplacement("\"effective\": " + Json.write(printed.get("effective"))));
        if (!parse(Json.parseObject(out)).withholding().semiMonthly().equals(
                starter().withholding().semiMonthly())) {
            throw new IllegalStateException("the withholding table could not be replaced in the rate file:"
                    + " type the printed rows in yourself and restart");
        }
        return out;
    }

    static Rates parse(Map<String, Object> m) {
        return new Rates(sss(section(m, "sss")), philHealth(section(m, "philhealth")),
                pagIbig(section(m, "pagibig")), withholding(section(m, "withholding")),
                factors(section(m, "factors")));
    }

    private static Map<String, Object> section(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v == null) {
            throw new IllegalArgumentException("the rate file has no \"" + key + "\" section");
        }
        return Codec.asMap(v);
    }

    private static Rates.Provenance provenance(Map<String, Object> m) {
        return new Rates.Provenance(Codec.bool(m, "verified"), Codec.str(m, "source"), Codec.str(m, "effective"));
    }

    private static Rates.Sss sss(Map<String, Object> m) {
        List<Rates.SssBracket> brackets = new ArrayList<>();
        for (Object o : Codec.list(m, "brackets")) {
            long[] c = cells(o, 8, "an SSS row");
            brackets.add(new Rates.SssBracket(c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7]));
        }
        if (brackets.isEmpty()) {
            throw new IllegalArgumentException("the sss section has no \"brackets\"");
        }
        return new Rates.Sss(provenance(m), brackets);
    }

    private static Rates.PhilHealth philHealth(Map<String, Object> m) {
        return new Rates.PhilHealth(provenance(m), rate(m, "premiumRatePercent"),
                Codec.centavos(m, "incomeFloor"), Codec.centavos(m, "incomeCeiling"),
                rate(m, "employeeSharePercent"));
    }

    private static Rates.PagIbig pagIbig(Map<String, Object> m) {
        return new Rates.PagIbig(provenance(m), Codec.centavos(m, "lowerBandCeiling"),
                rate(m, "employeeRateLowerPercent"), rate(m, "employeeRateUpperPercent"),
                rate(m, "employerRatePercent"), Codec.centavos(m, "maximumFundSalary"));
    }

    private static Rates.Withholding withholding(Map<String, Object> m) {
        List<Rates.TaxBracket> brackets = taxTable(m, "semiMonthly");
        if (brackets.isEmpty()) {
            throw new IllegalArgumentException("the withholding section has no \"semiMonthly\" brackets");
        }
        return new Rates.Withholding(provenance(m), brackets, Codec.centavos(m, "annualBenefitExclusion"));
    }

    static List<Rates.TaxBracket> taxTable(Map<String, Object> m, String key) {
        List<Rates.TaxBracket> brackets = new ArrayList<>();
        for (Object o : Codec.list(m, key)) {
            List<?> l = asList(o, "a withholding bracket");
            if (l.size() != 3) {
                throw new IllegalArgumentException("a withholding bracket needs 3 values"
                        + " [over, fixedTax, ratePercent], not " + l.size());
            }
            brackets.add(new Rates.TaxBracket(longOf(l.get(0), "over"), longOf(l.get(1), "fixedTax"),
                    decimal(l.get(2), "ratePercent")));
        }
        return brackets;
    }

    private static Rates.Factors factors(Map<String, Object> m) {
        return new Rates.Factors(Codec.integer(m, "workingDaysPerYear", 0),
                ContributionHalf.parse(Codec.str(m, "contributionHalf")));
    }

    private static long[] cells(Object o, int size, String what) {
        List<?> l = asList(o, what);
        if (l.size() != size) {
            throw new IllegalArgumentException(what + " needs " + size + " values, not " + l.size());
        }
        long[] out = new long[size];
        for (int i = 0; i < size; i++) {
            out[i] = longOf(l.get(i), what + " column " + (i + 1));
        }
        return out;
    }

    private static List<?> asList(Object o, String what) {
        if (o instanceof List<?> l) {
            return l;
        }
        throw new IllegalArgumentException(what + " must be a list of numbers");
    }

    private static long longOf(Object v, String what) {
        if (v instanceof BigDecimal d) {
            try {
                return d.longValueExact();
            } catch (ArithmeticException e) {
                throw new IllegalArgumentException(what + " must be a whole number of centavos, not "
                        + d.toPlainString());
            }
        }
        if (v instanceof String s) {
            return openmsme.payroll.domain.Money.parse(s);
        }
        throw new IllegalArgumentException(what + " must be a whole number of centavos");
    }

    private static BigDecimal rate(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v == null) {
            throw new IllegalArgumentException("the rate file is missing \"" + key + "\"");
        }
        return decimal(v, key);
    }

    private static BigDecimal decimal(Object v, String what) {
        if (v instanceof BigDecimal d) {
            return d;
        }
        if (v instanceof String s) {
            try {
                return new BigDecimal(s.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(what + " \"" + s + "\" is not a number");
            }
        }
        throw new IllegalArgumentException(what + " must be a number, as a number or in quotes");
    }
}
