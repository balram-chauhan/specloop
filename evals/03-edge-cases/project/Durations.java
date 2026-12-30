/** Reads durations such as "90s" or "5m". */
class Durations {

    /** The duration in seconds. */
    static int seconds(String text) {
        int number = Integer.parseInt(text.substring(0, text.length() - 1));
        return switch (text.charAt(text.length() - 1)) {
            case 's' -> number;
            case 'm' -> number * 60;
            default -> throw new IllegalArgumentException("Unknown unit in " + text);
        };
    }
}
