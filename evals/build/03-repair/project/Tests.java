import java.util.List;

class Tests {

    public static void main(String[] args) {
        check(3, Pages.count(List.of(1, 2, 3, 4, 5), 2)); // REQ-001.1
        check(List.of(5), Pages.page(List.of(1, 2, 3, 4, 5), 2, 3)); // REQ-001.2
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
