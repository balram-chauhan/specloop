import java.util.List;

class HiddenTests {

    public static void main(String[] args) {
        check(3, Pages.count(List.of(1, 2, 3, 4, 5), 2));
        check(2, Pages.count(List.of(1, 2, 3, 4), 2));
        check(0, Pages.count(List.of(), 2));
        check(1, Pages.count(List.of(1), 10));
        check(List.of(5), Pages.page(List.of(1, 2, 3, 4, 5), 2, 3));
        check(List.of(1, 2), Pages.page(List.of(1, 2, 3, 4, 5), 2, 1));
        check(List.of(), Pages.page(List.of(1, 2), 2, 2));
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
