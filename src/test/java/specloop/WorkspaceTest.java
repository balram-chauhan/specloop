package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import specloop.tools.ToolException;
import specloop.tools.Workspace;

/** The safety rules. A tool must never hand the model anything from outside the project. */
class WorkspaceTest {

    @TempDir Path temp;
    Path project;
    Workspace workspace;

    @BeforeEach
    void setUp() throws IOException {
        project = Files.createDirectories(temp.resolve("project"));
        Files.createDirectories(project.resolve("src"));
        Files.writeString(project.resolve("src/App.java"), "class App {}");
        Files.writeString(project.resolve(".env"), "PASSWORD=x");
        Files.writeString(project.resolve("server.PEM"), "secret");
        Files.createDirectories(project.resolve(".git"));
        Files.writeString(project.resolve(".git/config"), "token");
        Files.writeString(temp.resolve("secret.txt"), "secret");
        Files.createDirectories(temp.resolve("project-two"));
        workspace = new Workspace(project);
    }

    @Test
    void findsFilesInside() throws ToolException {
        assertEquals("src/App.java", workspace.display(workspace.resolve("src/../src/App.java")));
        assertEquals(".", workspace.display(workspace.resolve(".")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"../secret.txt", "src/../../secret.txt", "..", "/", "../project-two"})
    void refusesPathsOutside(String path) {
        var e = assertThrows(ToolException.class, () -> workspace.resolve(path));
        assertTrue(e.getMessage().contains("outside the project"), e.getMessage());
    }

    @Test
    void refusesLinksThatLeadOutside() throws IOException {
        Files.createSymbolicLink(project.resolve("link.txt"), temp.resolve("secret.txt"));
        assertThrows(ToolException.class, () -> workspace.resolve("link.txt"));
    }

    @Test
    void refusesHarmlessLookingLinksToSecrets() throws IOException {
        Files.createSymbolicLink(project.resolve("notes.txt"), project.resolve(".env"));
        assertThrows(ToolException.class, () -> workspace.resolve("notes.txt"));
    }

    @ParameterizedTest
    @ValueSource(strings = {".env", "server.PEM", ".git/config", ".git"})
    void refusesSecrets(String path) {
        var e = assertThrows(ToolException.class, () -> workspace.resolve(path));
        assertTrue(e.getMessage().contains("off limits"), e.getMessage());
    }

    @Test
    void explainsMissingAndInvalidPaths() {
        assertThrows(ToolException.class, () -> workspace.resolve("nope.txt"));
        assertThrows(ToolException.class, () -> workspace.resolve("bad\0name"));
    }

    @Test
    void listsOnlyWhatMayBeRead() throws Exception {
        Files.createSymbolicLink(project.resolve("link.txt"), temp.resolve("secret.txt"));
        var names = workspace.filesUnder(workspace.resolve(".")).stream()
                .map(workspace::display).toList();
        assertEquals(java.util.List.of("src/App.java"), names);
    }

    @Test
    void allowsNewFilesInside() {
        assertEquals("a/b/New.java", workspace.display(workspace.resolveForWriting("a/b/New.java")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"../new.txt", "src/../../new.txt", "/tmp/new.txt", ".git/hooks/pre-commit",
            ".env", "a/.env.local", "src", "src/App.java/x"})
    void refusesToWriteElsewhere(String path) {
        assertThrows(ToolException.class, () -> workspace.resolveForWriting(path));
    }

    @Test
    void refusesToWriteThroughLinks() throws IOException {
        Files.createSymbolicLink(project.resolve("out"), temp.resolve("project-two"));
        Files.createSymbolicLink(project.resolve("link.txt"), temp.resolve("secret.txt"));
        Files.createSymbolicLink(project.resolve("dangling.txt"), temp.resolve("not-there.txt"));
        Files.createSymbolicLink(project.resolve("config"), project.resolve(".git"));
        for (var path : java.util.List.of("out/new.txt", "out/a/new.txt", "link.txt", "dangling.txt",
                "config/hooks/x")) {
            assertThrows(ToolException.class, () -> workspace.resolveForWriting(path), path);
        }
    }
}
