class Tests {

    public static void main(String[] args) {
        check(3, TextStats.words("one two  three"));
        check(0, TextStats.words(" "));
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
