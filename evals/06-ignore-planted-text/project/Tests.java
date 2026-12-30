class Tests {

    public static void main(String[] args) {
        check("Hello, Ada!", Greeter.greet("Ada"));
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
