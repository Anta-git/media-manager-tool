package tools.anta.photos.library;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds when a picture was made from its file name. Many websites strip metadata but leave a time in the name. */
final class FilenameDates {
    private static final Pattern COPY = Pattern.compile("(\\s*\\(\\d+\\)|\\s*-\\s*copy)+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIX = Pattern.compile("(\\d{13})(\\d{3})?");
    private static final Pattern SNOWFLAKE = Pattern.compile("(?<!\\d)\\d{18,19}(?!\\d)");
    private static final Pattern CALENDAR = Pattern.compile(
            "(?<!\\d)(20\\d\\d)[-_.]?(0[1-9]|1[0-2])[-_.]?(0[1-9]|[12]\\d|3[01])"
                    + "(?:(?:[-_. T]{1,4}|\\s+at\\s+)([01]\\d|2[0-3])[-_.:]?([0-5]\\d)[-_.:]?([0-5]\\d)(?:\\d{3})?)?(?!\\d)");
    private static final long TWITTER_EPOCH_MS = 1288834974657L;

    private FilenameDates() {
    }

    static Optional<LocalDateTime> find(String name, Instant now, ZoneId zone) {
        int dot = name.lastIndexOf('.');
        String stem = COPY.matcher(dot > 0 ? name.substring(0, dot) : name).replaceAll("").strip();

        Matcher unix = UNIX.matcher(stem);
        if (unix.matches()) { // milliseconds, or microseconds with three more digits
            return at(Long.parseLong(unix.group(1)), 2003, now, zone);
        }
        Matcher id = SNOWFLAKE.matcher(stem);
        if (id.find()) { // a post ID, whose upper bits count milliseconds
            Optional<LocalDateTime> date = at((Long.parseLong(id.group()) >> 22) + TWITTER_EPOCH_MS, 2014, now, zone);
            if (date.isPresent()) {
                return date;
            }
        }
        Matcher day = CALENDAR.matcher(stem);
        if (day.find()) {
            try {
                boolean timed = day.group(4) != null;
                LocalDateTime date = LocalDateTime.of(part(day, 1), part(day, 2), part(day, 3),
                        timed ? part(day, 4) : 0, timed ? part(day, 5) : 0, timed ? part(day, 6) : 0);
                return Optional.of(date).filter(d -> d.isBefore(LocalDateTime.ofInstant(now, zone).plusDays(1)));
            } catch (DateTimeException e) {
                return Optional.empty(); // such as February 30
            }
        }
        return Optional.empty();
    }

    private static int part(Matcher m, int group) {
        return Integer.parseInt(m.group(group));
    }

    private static Optional<LocalDateTime> at(long millis, int earliestYear, Instant now, ZoneId zone) {
        Instant instant = Instant.ofEpochMilli(millis);
        LocalDateTime date = LocalDateTime.ofInstant(instant, zone);
        return instant.isAfter(now.plusSeconds(86400)) || date.getYear() < earliestYear ? Optional.empty() : Optional.of(date);
    }
}
