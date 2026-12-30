package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import specloop.change.Git;
import specloop.delivery.Build.Status;
import specloop.maintenance.HandMade;
import specloop.maintenance.Maintenance;
import specloop.requirements.Store;

@DisabledOnOs(OS.WINDOWS)
class MaintenanceTest {

    /** Passes while value.txt says good. */
    static final String TEST = "grep -q good value.txt";
    static final Duration LIMIT = Duration.ofSeconds(20);

    @TempDir Path project;
    @TempDir Path home;
    Git git;
    Store store;
    RoleScripts scripts;

    @BeforeEach
    void setUp() throws IOException {
        git = new Git(project);
        git.run("init", "--quiet", "--initial-branch=main");
        git.run("config", "user.name", "Ada");
        git.run("config", "user.email", "ada@example.com");
        write("value.txt", "good");
        write("a-test.txt", "REQ-001.1");
        store = new Store(project);
        write(Store.DRAFT, "## Greet\n\n- Prints Hello\n");
        store.approve();
        scripts = new RoleScripts(home.resolve("0"));
    }

    void write(String file, String text) throws IOException {
        Files.writeString(project.resolve(file), text);
        git.run("add", "--all", "--", ".", ":!" + Store.DRAFT);
        if (!file.equals(Store.DRAFT)) {
            git.run("commit", "--quiet", "--message", "Write " + file);
        }
    }

    int number;

    Maintenance.Result maintain() throws IOException {
        number++;
        var result = new Maintenance(scripts.steps(), TEST, LIMIT, q -> true)
                .run(Maintenance.prepare(project, "" + number, null));
        assertEquals("", git.run("status", "--porcelain", "--untracked-files=no"));
        assertEquals(1, git.run("worktree", "list").lines().count());
        return result;
    }

    void analystSaves(String arguments) throws IOException {
        scripts = new RoleScripts(home.resolve("" + number + "a"));
        scripts.analyst(List.of(c -> callTool("save_requirements", arguments), c -> answer("Done")));
    }

    @Test
    void costsNothingWhenAllIsWell() throws IOException {
        var result = maintain();
        assertEquals(Status.NOTHING_TO_DO, result.repair().status());
        assertEquals(0, scripts.steps().calls());
        assertEquals("", git.run("branch", "--list", "specloop/*"));
    }

    @Test
    void comparesEachChangeByHandOnce() throws IOException {
        write("value.txt", "very good");
        analystSaves("{\"requirements\":[],\"assumptions\":[\"Tidied\"],\"questions\":[]}");
        var result = maintain();
        assertEquals(1, result.handMade().size());
        assertTrue(result.handMade().getFirst().endsWith("Ada: Write value.txt"));
        assertTrue(scripts.asked("+very good"));
        assertFalse(result.drafted());
        assertFalse(store.hasDraft());
        assertEquals(Status.NOTHING_TO_DO, result.repair().status());
        scripts = new RoleScripts(home.resolve("again"));
        assertEquals(List.of(), maintain().handMade());
    }

    @Test
    void proposesRequirementsAndThenWaits() throws IOException {
        write("value.txt", "bad"); // The tests fail too, but the person has to decide first.
        analystSaves("""
                {"requirements":[{"id":"REQ-001","title":"Greet","description":"","criteria":["Prints Hi"]}],
                "assumptions":[],"questions":[]}""");
        var result = maintain();
        assertTrue(result.drafted());
        assertEquals("Prints Hi", store.draft().requirements().all().getFirst().criteria().getFirst().text());
        assertEquals("Prints Hello", store.approved().all().getFirst().criteria().getFirst().text());
        assertThrows(IllegalArgumentException.class, this::maintain);

        store.approve();
        scripts = new RoleScripts(home.resolve("b"));
        scripts.developer(List.of(BuildTest.write("value.txt", "good"), BuildTest.write("a-test.txt", "REQ-001.2"),
                c -> answer("Done")));
        result = maintain();
        assertEquals(List.of(), result.handMade()); // The approval is no change to the code.
        assertEquals(Status.READY, result.repair().status());
    }

    @Test
    void repairsWhatIsBrokenOnABranch() throws IOException {
        write("value.txt", "bad");
        analystSaves("{\"requirements\":[],\"assumptions\":[],\"questions\":[]}");
        scripts.developer(BuildTest.writes("value.txt", "good"));
        assertFalse(Maintenance.check(project, TEST, LIMIT).isEmpty());
        assertEquals(Status.READY, maintain().repair().status());
        assertTrue(scripts.asked("- The tests fail:"));
        git.run("merge", "--quiet", "specloop/" + number);
        assertEquals(List.of(), Maintenance.check(project, TEST, LIMIT));
        // What an agent wrote is not a change by hand.
        assertEquals(List.of(), HandMade.between(git, HandMade.start(git), "HEAD").titles());
    }

    @Test
    void aDiscardedDraftIsNotLost() throws IOException {
        write(Store.DRAFT, "## Other\n\n- x\n");
        store.discard();
        assertFalse(store.hasDraft());
        assertEquals("## Other\n\n- x\n",
                Files.readString(project.resolve(".git/specloop/drafts-discarded-1/00001.md")));
        assertThrows(IllegalArgumentException.class, store::discard);
    }
}
