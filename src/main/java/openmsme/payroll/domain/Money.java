package openmsme.payroll.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Peso amounts, always as a whole number of centavos in a {@code long}. No
 * binary floating point touches money anywhere in this tool: a rate is applied
 * through {@link BigDecimal} and rounded once, to the centavo, half up.
 *
 * <p>A payslip that is one centavo out from the employee's own arithmetic is a
 * payslip the employee does not trust, so every rounding point is explicit.
 */
public final class Money {

    /** Twelve digits of centavos is ten billion pesos: far past any micro-employer's payroll. */
    private static final long LIMIT = 1_000_000_000_000L;

    private Money() {
    }

    /** Parses "12,345.67", "12345.6", "12345" or "" (zero) into centavos. */
    public static long parse(String text) {
        String s = text == null ? "" : text.trim().replace(",", "").replace("₱", "").replace("PHP", "").trim();
        if (s.isEmpty()) {
            return 0L;
        }
        BigDecimal d;
        try {
            d = new BigDecimal(s);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("\"" + text + "\" is not an amount (use 12345.67)");
        }
        if (d.scale() > 2) {
            throw new IllegalArgumentException("\"" + text + "\" has more than two decimal places");
        }
        try {
            return check(d.movePointRight(2).longValueExact());
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("\"" + text + "\" is too large to be a payroll amount");
        }
    }

    /** Formats centavos as "12,345.67" — no currency symbol, so it suits CSV too. */
    public static String format(long centavos) {
        boolean negative = centavos < 0;
        String digits = Long.toString(Math.abs(centavos));
        while (digits.length() < 3) {
            digits = "0" + digits;
        }
        String pesos = digits.substring(0, digits.length() - 2);
        String cents = digits.substring(digits.length() - 2);
        StringBuilder grouped = new StringBuilder();
        for (int i = 0; i < pesos.length(); i++) {
            if (i > 0 && (pesos.length() - i) % 3 == 0) {
                grouped.append(',');
            }
            grouped.append(pesos.charAt(i));
        }
        return (negative ? "-" : "") + grouped + "." + cents;
    }

    /** {@code amount} times {@code percent} per cent, rounded to the centavo, half up. */
    public static long percent(long amount, BigDecimal percent) {
        return check(BigDecimal.valueOf(amount)
                .multiply(percent)
                .movePointLeft(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact());
    }

    /** {@code amount} times {@code numerator / denominator}, rounded to the centavo, half up. */
    public static long share(long amount, long numerator, long denominator) {
        if (denominator == 0) {
            throw new IllegalArgumentException("cannot divide by zero");
        }
        return check(BigDecimal.valueOf(amount)
                .multiply(BigDecimal.valueOf(numerator))
                .divide(BigDecimal.valueOf(denominator), 0, RoundingMode.HALF_UP)
                .longValueExact());
    }

    public static long clamp(long amount, long low, long high) {
        if (low > high) {
            throw new IllegalArgumentException("the floor " + format(low) + " is above the ceiling " + format(high));
        }
        return Math.max(low, Math.min(high, amount));
    }

    public static long sum(long... amounts) {
        long total = 0;
        for (long a : amounts) {
            total += a;
        }
        return check(total);
    }

    /** Rejects an amount that cannot be a payroll figure, so a typo cannot overflow the arithmetic. */
    public static long check(long centavos) {
        if (centavos > LIMIT || centavos < -LIMIT) {
            throw new IllegalArgumentException("the amount " + centavos + " centavos is out of range");
        }
        return centavos;
    }

    public static long requireNotNegative(long centavos, String what) {
        if (centavos < 0) {
            throw new IllegalArgumentException(what + " cannot be negative");
        }
        return check(centavos);
    }
}
