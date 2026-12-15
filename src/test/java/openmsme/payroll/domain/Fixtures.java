package openmsme.payroll.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * A small, deliberately synthetic rate table. The figures are round numbers
 * nobody could mistake for a published schedule, so these tests pin the
 * arithmetic and the order of operations rather than anybody's current circular
 * — which is the whole point of keeping the real figures in a file the employer
 * edits.
 */
final class Fixtures {

    private Fixtures() {
    }

    static final Rates.Provenance CHECKED = new Rates.Provenance(true, "test fixture", "test");
    static final Rates.Provenance UNCHECKED = new Rates.Provenance(false, "test fixture", "test");

    /** Three SSS rows: a floor row, a middle row, and an open-ended row with a provident share. */
    static Rates.Sss sss(Rates.Provenance p) {
        return new Rates.Sss(p, List.of(
                new Rates.SssBracket(0, 999_999, 1_000_000, 50_000, 100_000, 1_000, 0, 0),
                new Rates.SssBracket(1_000_000, 1_999_999, 1_500_000, 75_000, 150_000, 3_000, 0, 0),
                new Rates.SssBracket(2_000_000, 0, 2_500_000, 100_000, 200_000, 3_000, 25_000, 50_000)));
    }

    static Rates rates() {
        return rates(CHECKED, ContributionHalf.SECOND);
    }

    static Rates rates(Rates.Provenance p, ContributionHalf half) {
        return new Rates(
                sss(p),
                new Rates.PhilHealth(p, new BigDecimal("5.0"), 1_000_000, 10_000_000, new BigDecimal("50")),
                new Rates.PagIbig(p, 150_000, new BigDecimal("1.0"), new BigDecimal("2.0"),
                        new BigDecimal("2.0"), 1_000_000),
                new Rates.Withholding(p, List.of(
                        new Rates.TaxBracket(0, 0, BigDecimal.ZERO),
                        new Rates.TaxBracket(1_041_667, 0, new BigDecimal("15")),
                        new Rates.TaxBracket(1_666_667, 93_750, new BigDecimal("20"))), 9_000_000),
                new Rates.Factors(313, half));
    }

    /** An employee on a monthly basic salary given in pesos. */
    static Employee employee(String id, String name, long monthlyPesos) {
        return new Employee(id, name, "EMP-" + id, "Operator", monthlyPesos * 100, 0,
                "34-1234567-8", "12-345678901-2", "1234-5678-9012", "123-456-789-000", true);
    }
}
