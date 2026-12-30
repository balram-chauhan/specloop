class HiddenTests {

    public static void main(String[] args) {
        check("three", TextStats.longestWord("one three two"));
        check("one", TextStats.longestWord("one two"));
        check("", TextStats.longestWord("  \n "));
        check("word", TextStats.longestWord("\n a\tword  is"));
        check(3, TextStats.words("one two  three"));
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
