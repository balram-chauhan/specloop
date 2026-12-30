import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

class HiddenTests {

    public static void main(String[] args) throws Exception {
        check("212.0 F / 0", run("100", "C"));
        check("0.0 C / 0", run("32", "F"));
        check("-459.7 F / 0", run("-273.15", "C"));
        check("98.6 F / 0", run("37", "C"));
        check("Impossible temperature / 2", run("-274", "C"));
        check("Impossible temperature / 2", run("-460", "F"));
        check("Usage: java Convert.java NUMBER C|F / 2", run("warm", "C"));
        check("Usage: java Convert.java NUMBER C|F / 2", run("10", "K"));
        check("Usage: java Convert.java NUMBER C|F / 2", run());
        System.out.println("All passed.");
    }

    /** What the program prints, on both outputs, and its exit code. */
    static String run(String... args) throws Exception {
        var command = new ArrayList<String>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), "Convert.java"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes()).lines()
                .filter(line -> !line.startsWith("Picked up ")).reduce("", (a, b) -> a + b);
        return output.strip() + " / " + process.waitFor();
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
