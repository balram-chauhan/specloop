/** Reads times such as "1:30". */
class Times {

    /** The number of minutes. */
    static int parse(String text) {
        String[] parts = text.split(":");
        return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
    }
}
