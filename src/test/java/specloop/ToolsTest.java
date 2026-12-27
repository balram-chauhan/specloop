package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import specloop.tools.ListFiles;
import specloop.tools.ReadFile;
import specloop.tools.SearchFiles;
import specloop.tools.Tool;
import specloop.tools.ToolException;
import specloop.tools.ToolInput;
import specloop.tools.Workspace;

class ToolsTest {

    @TempDir Path project;
    Workspace workspace;

    @BeforeEach
    void setUp() throws IOException {
        workspace = new Workspace(project);
        Files.createDirectories(project.resolve("src"));
        Files.writeString(project.resolve("src/App.java"), "class App {\n  int Count;\n}\n");
        Files.write(project.resolve("logo.png"), new byte[] {(byte) 0x89, 'P', (byte) 0xff, 0});
    }

    static String run(Tool tool, Map<String, Object> input) throws ToolException {
        return tool.run(new ToolInput(input));
    }

    @Test
    void listsFiles() throws ToolException {
        assertEquals("logo.png\nsrc/App.java", run(new ListFiles(workspace), Map.of()));
        assertEquals("src/App.java", run(new ListFiles(workspace), Map.of("folder", "src")));
    }

    @Test
    void readsWithLineNumbers() throws ToolException {
        assertEquals("1: class App {\n2:   int Count;\n3: }\n",
                run(new ReadFile(workspace), Map.of("path", "src/App.java")));
    }

    @Test
    void readsLongFilesInParts() throws Exception {
        Files.writeString(project.resolve("long.txt"),
                IntStream.rangeClosed(1, 450).mapToObj(i -> "row " + i)
                        .collect(Collectors.joining("\n")));
        String first = run(new ReadFile(workspace), Map.of("path", "long.txt"));
        assertTrue(first.contains("400: row 400\n"));
        assertFalse(first.contains("401: "));
        assertTrue(first.endsWith("[50 more lines. Continue with start_line 401.]"));
        String rest = run(new ReadFile(workspace), Map.of("path", "long.txt", "start_line", 401));
        assertTrue(rest.startsWith("401: row 401\n") && rest.endsWith("450: row 450\n"));
    }

    @Test
    void searchesTextFilesAndSkipsTheRest() throws ToolException {
        assertEquals("src/App.java:2: int Count;",
                run(new SearchFiles(workspace), Map.of("text", "COUNT")));
        assertEquals("No matches.", run(new SearchFiles(workspace), Map.of("text", "missing")));
    }

    @Test
    void explainsMistakesToTheModel() {
        var read = new ReadFile(workspace);
        assertProblem("'path' is required", read, Map.of());
        assertProblem("'path' is required", read, Map.of("path", 7));
        assertProblem("must be a whole number", read, Map.of("path", "src/App.java", "start_line", "x"));
        assertProblem("has lines 1 to 3", read, Map.of("path", "src/App.java", "start_line", 9));
        assertProblem("is not a text file", read, Map.of("path", "logo.png"));
        assertProblem("Use list_files", read, Map.of("path", "src"));
        assertProblem("Use read_file", new ListFiles(workspace), Map.of("folder", "logo.png"));
    }

    static void assertProblem(String expected, Tool tool, Map<String, Object> input) {
        var e = assertThrows(ToolException.class, () -> run(tool, input));
        assertTrue(e.getMessage().contains(expected), e.getMessage());
    }
}
