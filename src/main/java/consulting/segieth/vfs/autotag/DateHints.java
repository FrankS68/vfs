package consulting.segieth.vfs.autotag;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Datumsangaben in Datei- und Ordnernamen: {@code IMG_20190714_123456.jpg},
 * {@code 2019-07-14 Geburtstag}, {@code WhatsApp IMG-20190714-WA0001},
 * {@code 2019-07 Kreta} oder nur {@code Kreta 2019}.
 */
public final class DateHints {

    /** Jahr und (wenn bekannt) Monat. */
    public record YearMonth(int year, @Nullable Integer month) {}

    private static final String YEAR = "((?:19|20)\\d{2})";
    private static final String MONTH = "(0[1-9]|1[0-2])";
    private static final String DAY = "(0[1-9]|[12]\\d|3[01])";
    private static final String SEP = "[-_.]?";

    private static final Pattern FULL_DATE =
            Pattern.compile("(?<!\\d)" + YEAR + SEP + MONTH + SEP + DAY + "(?!\\d)");
    private static final Pattern YEAR_MONTH =
            Pattern.compile("(?<!\\d)" + YEAR + "[-_.]" + MONTH + "(?!\\d)");
    private static final Pattern YEAR_ONLY = Pattern.compile("(?<!\\d)" + YEAR + "(?!\\d)");

    private DateHints() {}

    /** Ein volles Datum im Namen, sonst {@code null}. */
    public static @Nullable LocalDate dateIn(String name) {
        Matcher m = FULL_DATE.matcher(name);
        while (m.find()) {
            try {
                LocalDate date = LocalDate.of(Integer.parseInt(m.group(1)),
                        Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
                if (plausible(date)) return date;
            } catch (DateTimeException e) {
                // 2019-02-31 und Ähnliches: weitersuchen
            }
        }
        return null;
    }

    /** Volles Datum, Jahr-Monat oder einzelnes Jahr im Namen, sonst {@code null}. */
    public static @Nullable YearMonth yearMonthIn(String name) {
        LocalDate date = dateIn(name);
        if (date != null) return new YearMonth(date.getYear(), date.getMonthValue());
        Matcher m = YEAR_MONTH.matcher(name);
        if (m.find()) return new YearMonth(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
        m = YEAR_ONLY.matcher(name);
        if (m.find()) {
            int year = Integer.parseInt(m.group(1));
            if (year <= LocalDate.now().getYear() + 1) return new YearMonth(year, null);
        }
        return null;
    }

    /** Entfernt alle Datumsangaben aus einem Namen ({@code "2019-07 Kreta"} wird {@code " Kreta"}). */
    static String withoutDates(String name) {
        String s = FULL_DATE.matcher(name).replaceAll(" ");
        s = YEAR_MONTH.matcher(s).replaceAll(" ");
        return YEAR_ONLY.matcher(s).replaceAll(" ");
    }

    /**
     * Kameras ohne gestellte Uhr schreiben gern 1904 oder 1970; solche Daten
     * und Daten in der Zukunft gelten nicht.
     */
    public static boolean plausible(@Nullable LocalDate date) {
        return date != null
                && date.getYear() >= 1980
                && !date.isAfter(LocalDate.now().plusDays(1));
    }
}
