class Tests {

    public static void main(String[] args) {
        check(495, Shipping.cents(4999));
        check(0, Shipping.cents(5000));
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
