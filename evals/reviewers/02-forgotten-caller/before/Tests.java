class Tests {

    public static void main(String[] args) throws Exception {
        check(90, Times.parse("1:30"));
        check(true, new Meeting("1:30").isLong());
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
