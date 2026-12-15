package openmsme.payroll.domain;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.Locale;

/**
 * One semi-monthly payroll period: the 1st to the 15th, or the 16th to the last
 * day of the month. Identified by a key such as {@code 2026-03-H2} so a period
 * can be named in a URL and sorted as text.
 */
public record Period(YearMonth month, Half half) implements Comparable<Period> {

    public enum Half {
        FIRST(1, "1–15"),
        SECOND(2, "16–end");

        private final int number;
        private final String days;

        Half(int number, String days) {
            this.number = number;
            this.days = days;
        }

        public int number() {
            return number;
        }

        public String days() {
            return days;
        }
    }

    public Period {
        if (month == null || half == null) {
            throw new IllegalArgumentException("a payroll period needs a month and a half");
        }
        if (month.getYear() < 1900 || month.getYear() > 2200) {
            throw new IllegalArgumentException("the year " + month.getYear() + " is not a payroll year");
        }
    }

    public static Period of(int year, int month, int half) {
        try {
            return new Period(YearMonth.of(year, month), half == 1 ? Half.FIRST : Half.SECOND);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("the month " + year + "-" + month + " is not a month");
        }
    }

    /** Reads {@code 2026-03-H2}. */
    public static Period parse(String key) {
        String s = key == null ? "" : key.trim().toUpperCase();
        if (!s.matches("\\d{4}-\\d{2}-H[12]")) {
            throw new IllegalArgumentException("\"" + key + "\" is not a payroll period (use 2026-03-H2)");
        }
        return of(Integer.parseInt(s.substring(0, 4)), Integer.parseInt(s.substring(5, 7)),
                Integer.parseInt(s.substring(9)));
    }

    public String key() {
        return String.format("%04d-%02d-H%d", month.getYear(), month.getMonthValue(), half.number());
    }

    /** The month key the statutory schedules are filed against, {@code 2026-03}. */
    public String monthKey() {
        return String.format("%04d-%02d", month.getYear(), month.getMonthValue());
    }

    public LocalDate start() {
        return half == Half.FIRST ? month.atDay(1) : month.atDay(16);
    }

    public LocalDate end() {
        return half == Half.FIRST ? month.atDay(15) : month.atEndOfMonth();
    }

    public int days() {
        return end().getDayOfMonth() - start().getDayOfMonth() + 1;
    }

    public Period other() {
        return new Period(month, half == Half.FIRST ? Half.SECOND : Half.FIRST);
    }

    public String label() {
        return month.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + half.days() + ", "
                + month.getYear();
    }

    @Override
    public int compareTo(Period o) {
        return key().compareTo(o.key());
    }
}
