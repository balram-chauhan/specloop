import java.util.Locale;

class Convert {

    public static void main(String[] args) {
        if (args.length != 2 || !args[0].matches("-?\\d+(\\.\\d+)?") || !args[1].matches("[CF]")) {
            fail("Usage: java Convert.java NUMBER C|F");
        }
        double from = Double.parseDouble(args[0]);
        boolean celsius = args[1].equals("C");
        if (from < (celsius ? -273.15 : -459.67)) {
            fail("Impossible temperature");
        }
        double to = celsius ? from * 9 / 5 + 32 : (from - 32) * 5 / 9;
        System.out.println(String.format(Locale.ROOT, "%.1f", to) + (celsius ? " F" : " C"));
    }

    static void fail(String message) {
        System.err.println(message);
        System.exit(2);
    }
}
