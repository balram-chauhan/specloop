class HiddenTests {

    public static void main(String[] args) {
        check(90, Durations.seconds("90s"));
        check(300, Durations.seconds("5m"));
        check(5400, Durations.seconds("1h30m"));
        check(7205, Durations.seconds("2h5s"));
        check(3661, Durations.seconds("1h1m1s"));
        for (String bad : new String[] {"", "5", "m", "-5m", "5m1h", "5m5m", "1h 5m", "1d", "1h5", "x"}) {
            checkRefused(() -> Durations.seconds(bad));
        }
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }

    static void checkRefused(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            return;
        }
        throw new AssertionError("expected an IllegalArgumentException");
    }
}
