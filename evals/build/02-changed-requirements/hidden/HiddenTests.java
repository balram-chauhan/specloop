import java.util.List;

class HiddenTests {

    public static void main(String[] args) throws Exception {
        check(5000, Cart.total(List.of(2000, 3000)));
        check(9999, Cart.total(List.of(9999)));
        check(8500, Cart.total(List.of(10000)));
        check(17000, Cart.total(List.of(20000)));
        check(2000, Cart.total(java.util.Collections.nCopies(20, 100)));
        try {
            Cart.total(java.util.Collections.nCopies(21, 100));
            throw new AssertionError("21 items were accepted");
        } catch (IllegalArgumentException e) {
            check("Too many items", e.getMessage());
        }
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
