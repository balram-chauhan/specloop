package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import specloop.tools.CommandRunner;
import specloop.tools.EditTools;
import specloop.tools.ReadTools;
import specloop.tools.TestTool;
import specloop.tools.ToolException;
import specloop.tools.Workspace;

class ToolsTest {

    static final String APP = "class App {\n  int Count;\n}\n";

    @TempDir Path project;
    ReadTools read;
    EditTools edit;

    @BeforeEach
    void setUp() throws IOException {
        var workspace = new Workspace(project);
        read = new ReadTools(workspace);
        edit = new EditTools(workspace, List.of(), file -> {});
        Files.createDirectories(project.resolve("src"));
        Files.writeString(project.resolve("src/App.java"), APP);
        Files.write(project.resolve("logo.png"), new byte[] {(byte) 0x89, 'P', (byte) 0xff, 0});
    }

    @Test
    void listsFiles() {
        assertEquals("logo.png\nsrc/App.java", read.listFiles(null));
        assertEquals("src/App.java", read.listFiles("src"));
    }

    @Test
    void readsWithLineNumbers() {
        assertEquals("1: class App {\n2:   int Count;\n3: }\n", read.readFile("src/App.java", null, null));
    }

    @Test
    void readsLongFilesInParts() throws IOException {
        Files.writeString(project.resolve("long.txt"), IntStream.rangeClosed(1, 450)
                .mapToObj(i -> "row " + i).collect(Collectors.joining("\n")));
        String first = read.readFile("long.txt", null, null);
        assertTrue(first.contains("400: row 400\n"));
        assertFalse(first.contains("401: "));
        assertTrue(first.endsWith("[50 more lines. Continue with startLine 401.]"));
        assertTrue(read.readFile("long.txt", 401, null).startsWith("401: row 401\n"));
        assertEquals("7: row 7\n8: row 8\n[442 more lines. Continue with startLine 9.]",
                read.readFile("long.txt", 7, 8));
        assertTrue(read.readFile("long.txt", 440, 999).endsWith("450: row 450\n"));
        assertTrue(read.readFile("long.txt", 1, 450).endsWith("Continue with startLine 401.]"));
    }

    @Test
    void searchesTextFilesAndSkipsTheRest() {
        assertEquals("src/App.java:2: int Count;", read.searchFiles("COUNT", null));
        assertEquals("No matches.", read.searchFiles("missing", null));
    }

    @Test
    void replacesText() throws IOException {
        edit.replaceText("src/App.java", "int Count", "long count");
        assertEquals("class App {\n  long count;\n}\n", Files.readString(project.resolve("src/App.java")));
        assertEquals(Set.of("src/App.java"), edit.changedFiles());
    }

    @Test
    void keepsWindowsLineEndings() throws IOException {
        Files.writeString(project.resolve("win.txt"), "a\r\nb\r\nc\r\n");
        edit.replaceText("win.txt", "a\nb", "a\nx\nb");
        assertEquals("a\r\nx\r\nb\r\nc\r\n", Files.readString(project.resolve("win.txt")));
    }

    @Test
    void createsAndReplacesFiles() throws IOException {
        assertEquals("Created a/b.txt.", edit.writeFile("a/b.txt", "one"));
        assertEquals("Replaced a/b.txt.", edit.writeFile("a/b.txt", "two"));
        assertEquals("two", Files.readString(project.resolve("a/b.txt")));
    }

    @Test
    void explainsMistakesToTheModel() {
        assertProblem("'path' is required", () -> read.readFile(null, null, null));
        assertProblem("has lines 1 to 3", () -> read.readFile("src/App.java", 9, null));
        assertProblem("must not be before", () -> read.readFile("src/App.java", 3, 2));
        assertProblem("is not a text file", () -> read.readFile("logo.png", null, null));
        assertProblem("Use list_files", () -> read.readFile("src", null, null));
        assertProblem("Use read_file", () -> read.listFiles("logo.png"));
        assertProblem("is not in src/App.java", () -> edit.replaceText("src/App.java", "nope", "x"));
        assertProblem("more than once", () -> edit.replaceText("src/App.java", "\n", "x"));
        assertProblem("There is no file", () -> edit.replaceText("new.txt", "a", "b"));
        assertProblem("must not be before", () -> read.readFile("src/App.java", 3, 2));
        assertProblem("is not a text file", () -> edit.replaceText("logo.png", "P", "b"));
        assertProblem("'content' is required", () -> edit.writeFile("x.txt", null));
        assertEquals(Set.of(), edit.changedFiles());
    }

    static void assertProblem(String expected, Executable action) {
        var e = assertThrows(ToolException.class, action);
        assertTrue(e.getMessage().contains(expected), e.getMessage());
    }

    @Test
    void asksBeforeRunningTests() {
        var runner = new CommandRunner(project, Duration.ofSeconds(20));
        assertProblem("did not allow", new TestTool(runner, "echo ran", question -> false)::runTests);
        assertEquals("The tests passed.\nran", new TestTool(runner, "echo ran", question -> true).runTests());
        assertTrue(new TestTool(runner, "exit 3", question -> true).runTests().startsWith("The tests failed."));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void stopsCommandsThatTakeTooLongAndTheirChildren() throws Exception {
        long start = System.nanoTime();
        // The child would write the file after two seconds if it were left running.
        var result = new CommandRunner(project, Duration.ofMillis(500))
                .run("echo begun; (sleep 2; touch late.txt) & wait");
        assertTrue(Duration.ofNanos(System.nanoTime() - start).toMillis() < 2000);
        assertFalse(result.passed());
        assertTrue(result.output().startsWith("begun"));
        Thread.sleep(2200);
        assertFalse(Files.exists(project.resolve("late.txt")));
    }
}
