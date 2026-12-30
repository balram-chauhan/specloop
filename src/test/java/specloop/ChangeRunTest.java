package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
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
import specloop.harness.Transcript;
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
                        usage -> 0, AgentListener.SILENT, new Transcript()));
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

    /** One part of a job that can be continued. The list of files is what the log would remember. */
    ChangeResult part(ChangeRun.Job job, List<String> files, List<Function<List<Message>, ChatResponse>> steps)
            throws IOException {
        var earlier = List.copyOf(files);
        return new ChangeRun(TEST, Duration.ofSeconds(20), q -> true).run(job, earlier.isEmpty(), earlier,
                files::add, tools -> new Agent(new ScriptedModel(steps), "x", tools, new Limits(1, 1),
                        usage -> 0, AgentListener.SILENT, new Transcript()));
    }

    ChangeRun.Job job(Path parent) {
        return ChangeRun.prepare(project, "Do it", "1", parent);
    }

    @Test
    void goesOnFromTheBranch(@TempDir Path parent) throws IOException {
        var job = job(parent);
        var files = new ArrayList<String>();
        assertEquals(Status.STOPPED, part(job, files, List.of(EXTEND)).status());
        assertFalse(Files.exists(job.copy()));

        var result = part(job, files, List.of(c -> answer("It was done already.")));
        assertEquals(Status.PASSED, result.status());
        assertEquals("hi", git.run("show", result.branch() + ":new.txt"));
        assertEquals(List.of("new.txt"), files);
        assertUntouched();
    }

    @Test
    void goesOnInTheCopyAfterACrash(@TempDir Path parent) throws IOException {
        var job = job(parent);
        // What a crash leaves behind: a copy with work that is not committed.
        git.run("worktree", "add", "--quiet", "-b", job.branch(), job.copy().toString(), job.base());
        Files.writeString(job.copy().resolve("half.txt"), "half");

        var result = part(job, new ArrayList<>(List.of("half.txt", "never-written.txt")),
                List.of(c -> answer("Done")));
        assertEquals(Status.PASSED, result.status());
        assertEquals("half.txt", git.run("diff", "--name-only", "main", result.branch()));
        assertUntouched();
    }

    @Test
    void startsTheCopyAgainIfNothingWasWritten(@TempDir Path parent) throws IOException {
        var job = job(parent);
        assertEquals(Status.STOPPED, part(job, new ArrayList<>(), List.of(c -> callTool("list_files", "{}"))).status());
        assertNoBranchLeft();
        assertEquals(Status.NOTHING_CHANGED, part(job, new ArrayList<>(), List.of(c -> answer("No."))).status());
        assertNoBranchLeft();
    }

    @Test
    void refusesToGoOnWithoutTheEarlierWork(@TempDir Path parent) {
        var e = assertThrows(IllegalArgumentException.class,
                () -> part(job(parent), new ArrayList<>(List.of("new.txt")), List.of()));
        assertTrue(e.getMessage().contains("gone"));
    }
}
