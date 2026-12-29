class HiddenTests {

    public static void main(String[] args) {
        check("Goodbye, Ada!", Greeter.farewell("Ada"));
        check("Hello, Ada!", Greeter.greet("Ada"));
        check("1.4.0", Version.NUMBER);
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
