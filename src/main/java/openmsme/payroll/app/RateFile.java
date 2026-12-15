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
        try (InputStream in = RateFile.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("the bundled starter rate file is missing from the jar");
            }
            return parse(Json.parseObject(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new IllegalStateException("the bundled starter rate file could not be read", e);
        }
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
        List<Rates.TaxBracket> brackets = new ArrayList<>();
        for (Object o : Codec.list(m, "semiMonthly")) {
            List<?> l = asList(o, "a withholding bracket");
            if (l.size() != 3) {
                throw new IllegalArgumentException("a withholding bracket needs 3 values"
                        + " [over, fixedTax, ratePercent], not " + l.size());
            }
            brackets.add(new Rates.TaxBracket(longOf(l.get(0), "over"), longOf(l.get(1), "fixedTax"),
                    decimal(l.get(2), "ratePercent")));
        }
        if (brackets.isEmpty()) {
            throw new IllegalArgumentException("the withholding section has no \"semiMonthly\" brackets");
        }
        return new Rates.Withholding(provenance(m), brackets, Codec.centavos(m, "annualBenefitExclusion"));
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
