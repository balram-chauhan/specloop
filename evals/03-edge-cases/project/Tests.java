class Tests {

    public static void main(String[] args) {
        check(90, Durations.seconds("90s"));
        check(300, Durations.seconds("5m"));
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
