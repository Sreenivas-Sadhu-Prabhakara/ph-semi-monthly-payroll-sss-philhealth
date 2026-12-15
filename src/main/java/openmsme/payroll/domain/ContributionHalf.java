package openmsme.payroll.domain;

/**
 * Which semi-monthly period carries the month's statutory contributions. The
 * contributions themselves are monthly amounts; how an employer spreads them
 * over the two cut-offs is the employer's own practice, so it is a setting.
 */
public enum ContributionHalf {

    /** The whole month's contributions come out of the 1st-to-15th payroll. */
    FIRST("the whole month in the first cut-off"),

    /** The whole month's contributions come out of the 16th-to-end payroll. */
    SECOND("the whole month in the second cut-off"),

    /** Half in each cut-off; an odd centavo falls in the second, so the month totals exactly. */
    SPLIT("half in each cut-off");

    private final String label;

    ContributionHalf(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** The part of a monthly contribution that falls in {@code half}. */
    public long portion(long monthly, Period.Half half) {
        return switch (this) {
            case FIRST -> half == Period.Half.FIRST ? monthly : 0L;
            case SECOND -> half == Period.Half.SECOND ? monthly : 0L;
            case SPLIT -> {
                long first = monthly / 2;
                yield half == Period.Half.FIRST ? first : monthly - first;
            }
        };
    }

    public static ContributionHalf parse(String text) {
        String s = text == null ? "" : text.trim().toUpperCase();
        if (s.isEmpty()) {
            return SECOND;
        }
        for (ContributionHalf c : values()) {
            if (c.name().equals(s)) {
                return c;
            }
        }
        throw new IllegalArgumentException("the contribution half must be FIRST, SECOND or SPLIT, not \"" + text + "\"");
    }
}
