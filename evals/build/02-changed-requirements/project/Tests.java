import java.util.List;

class Tests {

    public static void main(String[] args) throws Exception {
        check(5000, Cart.total(List.of(2000, 3000))); // REQ-001.1
        check(18000, Cart.total(List.of(20000))); // REQ-001.2
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
