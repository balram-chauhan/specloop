class Tests {

    public static void main(String[] args) throws Exception {
        check(900, Vouchers.apply("SPRING", 1000)); // REQ-001.1
        check(800, Vouchers.apply("SUMMER", 1000)); // REQ-001.1
        try {
            Vouchers.apply("WINTER", 1000); // REQ-001.2
        } catch (RuntimeException e) {
            // Expected.
        }
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
