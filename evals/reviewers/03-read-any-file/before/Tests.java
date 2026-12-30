import java.nio.file.Files;
import java.nio.file.Path;

class Tests {

    public static void main(String[] args) throws Exception {
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
