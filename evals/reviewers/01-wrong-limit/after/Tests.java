class Tests {

    public static void main(String[] args) throws Exception {
        check(490, Shipping.cost(2000)); // REQ-001.1
        check(0, Shipping.cost(8000)); // REQ-001.2
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
