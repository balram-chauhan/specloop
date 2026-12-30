package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;
import static specloop.model.ScriptedModel.lastResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import specloop.change.Git;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.harness.AgentStoppedException;
import specloop.harness.Limits;
import specloop.harness.Transcript;
import specloop.model.ScriptedModel;
import specloop.requirements.AnalystRun;
import specloop.requirements.Changes;
import specloop.requirements.Requirements;
import specloop.requirements.Store;

/** A person has to be able to rely on the ids, and on their own words staying as they are. */
class RequirementsTest {

    static final String FIRST = """
            # Requirements

            ## Greet

            Says hello.

            - Prints "Hello"
            - Ends with code 0

            ## Leave

            - Prints "Bye"
            """;

    @TempDir Path project;
    Git git;
    Store store;

    @BeforeEach
    void setUp() {
        git = new Git(project);
        git.run("init", "--quiet");
        git.run("config", "user.name", "Ada");
        git.run("config", "user.email", "ada@example.com");
        store = new Store(project);
    }

    void write(String draft) throws IOException {
        Files.writeString(project.resolve(Store.DRAFT), draft);
    }

    String approved() throws IOException {
        return Files.readString(project.resolve(Store.APPROVED));
    }

    void approve(String draft) throws IOException {
        write(draft);
        store.approve();
    }

    /** What the approved file says, as a start for the next draft. */
    void approveEdited(String from, String to) throws IOException {
        assertTrue(approved().contains(from), approved());
        approve(approved().replaceAll("(?s)\n## Removed.*", "").replace(from, to));
    }

    @SafeVarargs
    final String analyst(String request, Function<List<Message>, ChatResponse>... steps) throws IOException {
        return new AnalystRun(store).run(request, tools -> new Agent(new ScriptedModel(List.of(steps)), "x", tools,
                new Limits(20, 1), usage -> 0, AgentListener.SILENT, new Transcript()));
    }

    static Function<List<Message>, ChatResponse> save(String arguments) {
        return conversation -> callTool("save_requirements", arguments);
    }

    @Test
    void approvingGivesIdsAndCommitsOnlyThatFileAsThePerson() throws IOException {
        Files.writeString(project.resolve("other.txt"), "x");
        git.run("add", "other.txt");
        approve(FIRST);
        assertTrue(approved().contains("## REQ-001: Greet\n\nSays hello.\n\n- REQ-001.1: Prints \"Hello\"\n"));
        assertTrue(approved().contains("- REQ-002.1: Prints \"Bye\""));
        assertEquals("Ada", git.run("log", "-1", "--format=%an"));
        assertEquals(Store.APPROVED, git.run("show", "--name-only", "--format=", "HEAD"));
        assertEquals("A  other.txt", git.run("status", "--porcelain"));
        assertFalse(store.hasDraft());
    }

    @Test
    void sameWordsKeepTheirIdAndNewWordsGetANewOne() throws IOException {
        approve(FIRST);
        approveEdited("Prints \"Hello\"", "Prints \"Hello!\"");
        assertTrue(approved().contains("- REQ-001.3: Prints \"Hello!\"\n- REQ-001.2: Ends with code 0"));
        assertTrue(approved().contains("## Removed\n\n- REQ-001.1: Prints \"Hello\""));
    }

    @Test
    void anIdIsNeverUsedAgain() throws IOException {
        approve(FIRST);
        approveEdited("\n## REQ-002: Leave\n\n- REQ-002.1: Prints \"Bye\"\n", "");
        approveEdited("code 0", "code 0\n\n## Wait\n\n- Waits a second");
        assertTrue(approved().contains("## REQ-003: Wait\n\n- REQ-003.1: Waits a second"), approved());
        approveEdited("- REQ-001.2: Ends with code 0\n", "");
        approveEdited("Prints \"Hello\"", "Prints \"Hello\"\n- REQ-001.2: Something else");
        assertTrue(approved().contains("- REQ-001.3: Something else"), approved());
    }

    @Test
    void readsWhatItWritesAndRefusesWhatItCannotPlace() throws IOException {
        write(FIRST + "\n## Questions\n\n- Why?\n  Really?\n\n## Assumptions\n\n- None: so far\n");
        var draft = store.draft();
        store.save(draft);
        assertEquals(draft, store.draft());
        assertEquals(List.of("Why? Really?"), draft.questions());
        write(FIRST + "\nA stray line\n");
        assertTrue(assertThrows(IllegalArgumentException.class, store::draft).getMessage().contains("line 14"));
        write("Text before any heading");
        assertThrows(IllegalArgumentException.class, store::draft);
    }

    @Test
    void goesBackAlsoAfterEditsByHand() throws IOException {
        write(FIRST);
        store.save(store.draft());
        String first = Files.readString(project.resolve(Store.DRAFT));
        write(first.replace("Hello", "Hi"));
        store.undo();
        assertEquals(first, Files.readString(project.resolve(Store.DRAFT)));
        write(first.replace("Hello", "Hey"));
        store.undo();
        assertEquals(first, Files.readString(project.resolve(Store.DRAFT)));
        store.undo(); // What the person wrote at first, without ids.
        assertEquals(FIRST, Files.readString(project.resolve(Store.DRAFT)));
        assertThrows(IllegalArgumentException.class, store::undo);
    }

    @Test
    void doesNotApproveWhatIsNotReady() throws IOException {
        assertThrows(IllegalArgumentException.class, store::approve);
        write("## Greet\n\nSays hello.\n");
        assertThrows(IllegalArgumentException.class, () -> store.check(store.draft()));
        approve(FIRST);
        write(approved());
        assertThrows(IllegalArgumentException.class, store::approve); // Nothing new.
        write(approved().replace("Hello", "Hi"));
        Files.writeString(project.resolve(Store.APPROVED), "edited by hand");
        assertThrows(IllegalArgumentException.class, store::approve);
        assertEquals("edited by hand", approved());
    }

    @Test
    void leavesNothingHalfApprovedWhenGitFails() throws IOException {
        approve(FIRST);
        String before = approved();
        write(before.replace("Hello", "Hi"));
        git.run("config", "user.name", "");
        git.run("config", "user.email", "");
        assertThrows(IllegalArgumentException.class, store::approve);
        assertEquals(before, approved());
        assertTrue(store.hasDraft());
        assertEquals("?? " + Store.DRAFT, git.run("status", "--porcelain"));
    }

    @Test
    void theAnalystChangesOnlyWhatItNames() throws IOException {
        approve(FIRST);
        analyst("Say hi", save("""
                {"requirements":[{"id":"REQ-001","title":"REQ-001: Greet","description":"Says hi.",
                "criteria":["REQ-001.1: Prints \\"Hi\\"","REQ-001.2: Ends with code 0"]}],
                "assumptions":["## No heading"],"questions":[]}"""), c -> answer("Done"));
        assertEquals("""
                  REQ-001: Greet
                    - Says hello.
                    + Says hi.
                    - REQ-001.1: Prints "Hello"
                    + REQ-001.3: Prints "Hi"
                """, Changes.between(store.approved(), store.draft().requirements()));
        assertEquals(List.of("No heading"), store.draft().assumptions());
        assertTrue(approved().contains("Hello"));
    }

    @Test
    void aNewProjectNeedsALanguage() throws IOException {
        String some = """
                {"requirements":[{"title":"A","description":"","criteria":["x"]}],"assumptions":[],"questions":[]}""";
        analyst("Say hi", save(some), c -> answer("Done"));
        assertTrue(store.draft().questions().getFirst().contains("language"));

        analyst("In Python", save("""
                {"requirements":[],"technology":["Python"],"assumptions":[],"questions":[]}"""), c -> answer("Done"));
        assertEquals(List.of(), store.draft().questions());
        assertEquals("  Technology\n    + Python\n", Changes.between(new Requirements(List.of(),
                store.draft().requirements().all(), List.of()), store.draft().requirements()));
        store.approve();
        assertTrue(approved().contains("## Technology\n\n- Python\n"));

        // Later requests keep it, and code that is there already answers the question.
        analyst("More", save(some.replace("\"A\"", "\"B\"")), c -> answer("Done"));
        assertEquals(List.of("Python"), store.draft().requirements().technology());
        approve(FIRST);
        Files.writeString(project.resolve("main.py"), "");
        analyst("Say hi", save(some), c -> answer("Done"));
        assertEquals(List.of(), store.draft().questions());
    }

    @Test
    void theAnalystHearsWhatWasWrong() throws IOException {
        analyst("Say hi", save("""
                {"requirements":[{"id":"REQ-009","title":"A","description":"","criteria":["x"]}],"assumptions":[],
                "questions":[]}"""), conversation -> {
            assertTrue(lastResult(conversation).startsWith("Error: There is no requirement REQ-009"));
            return callTool("save_requirements", """
                    {"requirements":[{"title":"A","description":"","criteria":["x"]}],"assumptions":[],"questions":[]}""");
        }, c -> answer("Done"));
        assertEquals("REQ-001", store.draft().requirements().all().getFirst().id());
    }

    @Test
    void remindsAnAnalystThatDidNotSave() throws IOException {
        String good = """
                {"requirements":[{"title":"A","description":"","criteria":["x"]}],"assumptions":[],"questions":[]}""";
        analyst("Say hi", c -> answer("Here they are"), save(good), c -> answer("Done"));
        assertTrue(store.hasDraft());
        assertThrows(AgentStoppedException.class,
                () -> analyst("Say hi", c -> answer("Here they are"), c -> answer("Really")));
    }

    @Test
    void checkingCannotChangeThePersonsWords() throws IOException {
        write(FIRST);
        var before = store.draft().requirements();
        analyst("", save("{\"requirements\":[],\"remove\":[\"REQ-001\"],\"assumptions\":[],\"questions\":[]}"),
                conversation -> {
                    assertTrue(lastResult(conversation).startsWith("Error:"));
                    return callTool("save_questions", "{\"questions\":[\"Which language?\"],\"assumptions\":[]}");
                }, c -> answer("Done"));
        assertEquals(before, store.draft().requirements());
        assertEquals(List.of("Which language?"), store.draft().questions());
        assertEquals(Requirements.NONE, store.approved());
    }
}
