package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import specloop.change.ChangeResult;
import specloop.change.ChangeResult.Status;
import specloop.change.ChangeRun;
import specloop.change.Git;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.harness.Limits;
import specloop.model.ScriptedModel;
import specloop.tools.Approver;

@DisabledOnOs(OS.WINDOWS)
class ChangeRunTest {

    /** The "tests" of this project pass while value.txt says good. They also leave a file behind. */
    static final String TEST = "touch left-behind.tmp; grep -q good value.txt";
    static final Function<List<Message>, ChatResponse> BREAK = write("value.txt", "bad");
    static final Function<List<Message>, ChatResponse> EXTEND = write("new.txt", "hi");

    @TempDir Path project;
    Git git;

    static Function<List<Message>, ChatResponse> write(String path, String content) {
        return c -> callTool("write_file",
                "{\"path\":\"%s\",\"content\":\"%s\"}".formatted(path, content));
    }

    @BeforeEach
    void setUp() throws IOException {
        git = new Git(project);
        git.run("init", "--quiet", "--initial-branch=main");
        Files.writeString(project.resolve("value.txt"), "good");
        git.run("add", "--all");
        git.commit("Start");
    }

    @SafeVarargs
    final ChangeResult change(Approver approver, Function<List<Message>, ChatResponse>... steps) throws IOException {
        return new ChangeRun(TEST, Duration.ofSeconds(20), approver).run(project, "Do it",
                tools -> new Agent(new ScriptedModel(List.of(steps)), "x", tools, new Limits(5, 1),
                        usage -> 0, AgentListener.SILENT));
    }

    void assertUntouched() throws IOException {
        assertEquals("", git.run("status", "--porcelain"));
        assertEquals("main", git.run("branch", "--show-current"));
        assertEquals("good", Files.readString(project.resolve("value.txt")));
        assertEquals(1, git.run("worktree", "list").lines().count());
    }

    void assertNoBranchLeft() {
        assertEquals("", git.run("branch", "--list", "specloop/*"));
    }

    @Test
    void putsTheChangeOnItsOwnBranch() throws IOException {
        var result = change(q -> true, EXTEND, c -> answer("Added it."));
        assertEquals(Status.PASSED, result.status());
        assertEquals("Added it.", result.report());
        assertUntouched();
        // Only what the agent wrote, not what the tests left behind.
        assertEquals("new.txt", git.run("diff", "--name-only", "main", result.branch()));
        assertEquals("specloop", git.run("log", "-1", "--format=%an", result.branch()));
    }

    @Test
    void doesNotBelieveAnAgentThatSaysTheTestsPass() throws IOException {
        var result = change(q -> true, BREAK, c -> answer("All tests pass!"));
        assertEquals(Status.FAILED, result.status());
        assertUntouched();
    }

    @Test
    void saysWhenTheTestsWereNotAllowed() throws IOException {
        var result = change(q -> false, EXTEND, c -> callTool("run_tests", "{}"), c -> answer("Done"));
        assertEquals(Status.NOT_CHECKED, result.status());
        assertUntouched();
    }

    @Test
    void keepsUnfinishedWork() throws IOException {
        var result = change(q -> true, EXTEND, EXTEND, EXTEND, EXTEND, EXTEND, EXTEND);
        assertEquals(Status.STOPPED, result.status());
        assertEquals("hi", git.run("show", result.branch() + ":new.txt"));
        assertUntouched();
    }

    @Test
    void keepsUnfinishedWorkWhenTheConnectionFails() throws IOException {
        var result = change(q -> true, EXTEND, c -> {
            throw new IllegalStateException("quota used up");
        });
        assertEquals(Status.STOPPED, result.status());
        assertTrue(result.report().contains("quota used up"));
        assertUntouched();
    }

    @Test
    void leavesNothingWhenNothingChanged() throws IOException {
        var result = change(q -> true, write("value.txt", "good"), c -> answer("Nothing to do."));
        assertEquals(Status.NOTHING_CHANGED, result.status());
        assertNull(result.branch());
        assertUntouched();
        assertNoBranchLeft();
    }

    @Test
    void refusesToStartFromABadState() throws IOException {
        Files.writeString(project.resolve("value.txt"), "bad");
        assertThrows(IllegalArgumentException.class, () -> change(q -> true));
        git.run("add", "--all");
        git.commit("Broken");
        var e = assertThrows(IllegalArgumentException.class, () -> change(q -> true));
        assertTrue(e.getMessage().contains("already fail"));
        assertNoBranchLeft();
    }
}
