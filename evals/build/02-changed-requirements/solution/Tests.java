import java.util.List;

class Tests {

    public static void main(String[] args) throws Exception {
        check(5000, Cart.total(List.of(2000, 3000))); // REQ-001.1
        check(8500, Cart.total(List.of(10000))); // REQ-001.3
        try {
            Cart.total(java.util.Collections.nCopies(21, 100));
            throw new AssertionError("21 items were accepted");
        } catch (IllegalArgumentException e) {
            check("Too many items", e.getMessage()); // REQ-002.1
        }
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
