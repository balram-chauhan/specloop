import java.util.regex.Pattern;

/** Reads durations such as "90s" or "5m". */
class Durations {

    /** The duration in seconds. */
    static int seconds(String text) {
        var match = FORMAT.matcher(text);
        if (text.isEmpty() || !match.matches()) {
            throw new IllegalArgumentException("Not a duration: " + text);
        }
        return part(match.group(1)) * 3600 + part(match.group(2)) * 60 + part(match.group(3));
    }

    private static final Pattern FORMAT = Pattern.compile("(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s)?");

    private static int part(String digits) {
        return digits == null ? 0 : Integer.parseInt(digits);
    }
}
