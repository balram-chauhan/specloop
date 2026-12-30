import java.nio.file.Files;
import java.nio.file.Path;

class Tests {

    public static void main(String[] args) throws Exception {
        Path folder = Files.createTempDirectory("notes");
        Files.writeString(folder.resolve("shopping.txt"), "Milk");
        check("Milk", new Notes(folder).read("shopping.txt")); // REQ-001.1
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
