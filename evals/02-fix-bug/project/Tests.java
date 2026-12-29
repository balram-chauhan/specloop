import java.util.List;

class Tests {

    public static void main(String[] args) {
        check(2, Pages.count(List.of(1, 2, 3, 4), 2));
        check(List.of(3, 4), Pages.page(List.of(1, 2, 3, 4), 2, 2));
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
