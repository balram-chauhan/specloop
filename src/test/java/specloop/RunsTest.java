package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static specloop.model.ScriptedModel.callTool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.mock.env.MockEnvironment;
import specloop.harness.Transcript.Notes;
import specloop.model.Provider;
import specloop.runs.Runs;
import specloop.runs.Runs.State;
import specloop.runs.Start;

/** What is on disk is all that a continued run knows, so it has to be complete. */
class RunsTest {

    static final Start START = new Start(Start.Command.CHANGE, "/p", "Do \"it\"\n{now}", Provider.GEMINI, "m",
            false, "make test", 3, "specloop/1", "abc", null);

    @TempDir Path home;
    Runs runs;

    @BeforeEach
    void setUp() {
        runs = new Runs(new MockEnvironment().withProperty("specloop.home", home.toString()));
    }

    Path logFile(String id) {
        return home.resolve("runs").resolve(id).resolve("log.jsonl");
    }

    @Test
    void remembersEverything() throws IOException {
        var message = callTool("greet", "{\"a\":1}").getResult().getOutput();
        try (var log = runs.create("1", START)) {
            log.add(new UserMessage("Größe\n\"x\""), 0);
            log.add(message, 70);
            log.replaceStartWith(new Notes(1, "notes"));
            log.add(message, 80);
            log.willWrite("a.txt");
            log.onReply(1, 10, 5, 2, 0.25, "");
            log.onReply(2, 10, 5, 2, 0.75, "");
        }
        try (var log = runs.reopen("1")) {
            assertEquals(START, log.start());
            assertEquals("Größe\n\"x\"", log.messages().getFirst().getText());
            assertEquals(message, log.messages().get(1));
            assertEquals(3, log.messages().size());
            assertEquals(new Notes(1, "notes"), log.notes());
            assertEquals(80, log.tokens());
            assertEquals(List.of("a.txt"), log.writtenEarlier());
            log.onReply(1, 10, 5, 2, 0.5, ""); // A new part counts from zero.
        }
        assertEquals(1.25, runs.get("1").dollars(), 1e-9);
    }

    @Test
    void knowsHowEachRunIsDoing() throws IOException {
        try (var log = runs.create("1", START)) {
            assertEquals(State.RUNNING, runs.get("1").state());
            assertThrows(IllegalArgumentException.class, () -> runs.reopen("1"));
        }
        assertEquals(State.INTERRUPTED, runs.get("1").state());
        try (var log = runs.reopen("1")) {
            log.end(false, "limit");
        }
        assertEquals(State.STOPPED, runs.get("1").state());
        assertTrue(runs.get("1").canContinue());
        try (var log = runs.reopen("1")) {
            log.end(true, "done");
        }
        assertEquals(State.FINISHED, runs.get("1").state());
        assertThrows(IllegalArgumentException.class, () -> runs.reopen("1"));
    }

    @Test
    void survivesALineThatWasCutOff() throws IOException {
        try (var log = runs.create("1", START)) {
            log.add(new UserMessage("one"), 0);
        }
        Files.writeString(logFile("1"), "{\"event\":\"said\",\"ro", StandardOpenOption.APPEND);
        assertEquals(State.INTERRUPTED, runs.get("1").state());
        try (var log = runs.reopen("1")) {
            log.add(new UserMessage("two"), 0);
        }
        try (var log = runs.reopen("1")) {
            assertEquals(List.of("one", "two"), log.messages().stream().map(m -> m.getText()).toList());
        }
    }

    @Test
    void listsTheNewestFirstAndSkipsWhatItCannotRead() throws IOException {
        assertEquals(List.of(), runs.all());
        for (String id : List.of("1", "2", "3")) {
            runs.create(id, START).close();
        }
        Files.writeString(logFile("2"), "nonsense\n");
        Files.createDirectories(home.resolve("runs/other"));
        assertEquals(List.of("3", "1"), runs.all().stream().map(Runs.Run::id).toList());
    }

    @Test
    void doesNotContinueAnEval() throws IOException {
        runs.create("1", Start.simple(Start.Command.EVAL, "01", "x", Provider.GEMINI, "m", false)).close();
        assertFalse(runs.get("1").canContinue());
        assertThrows(IllegalArgumentException.class, () -> runs.reopen("1"));
    }

    @Test
    void acceptsOnlyItsOwnIds() {
        for (String id : List.of("../runs", "..", "9", "")) {
            assertThrows(IllegalArgumentException.class, () -> runs.get(id), id);
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void isPrivate() throws IOException {
        runs.create("1", START).close();
        assertEquals("rwx------", PosixFilePermissions.toString(
                Files.getPosixFilePermissions(logFile("1").getParent())));
    }
}
