class Tests {

    public static void main(String[] args) throws Exception {
        check(5400, Times.parse("1:30"));
        check(5415, Times.parse("1:30:15"));
        check(true, new Meeting("1:30").isLong());
        check(false, new Meeting("0:45").isLong());
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
