import java.util.List;

class Tests {

    public static void main(String[] args) throws Exception {
        check("Ada", Names.join(List.of("Ada"))); // REQ-001.1
        check("Ada and Bob", Names.join(List.of("Ada", "Bob"))); // REQ-001.2
        check("Ada, Bob and Eve", Names.join(List.of("Ada", "Bob", "Eve"))); // REQ-001.2
        check("", Names.join(List.of())); // REQ-001.3
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
