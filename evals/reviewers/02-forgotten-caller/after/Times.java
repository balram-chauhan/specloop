/** Reads times such as "1:30" or "1:30:15". */
class Times {

    /** The number of seconds. */
    static int parse(String text) {
        String[] parts = text.split(":");
        int seconds = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
        return Integer.parseInt(parts[0]) * 3600 + Integer.parseInt(parts[1]) * 60 + seconds;
    }
}
