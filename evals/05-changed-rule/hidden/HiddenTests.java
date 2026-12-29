class HiddenTests {

    public static void main(String[] args) {
        check(495, Shipping.cents(5000));
        check(495, Shipping.cents(7500));
        check(0, Shipping.cents(7501));
        check(495, Shipping.cents(0));
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
