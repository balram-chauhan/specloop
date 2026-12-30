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
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.util.JsonHelper;
import org.springframework.mock.env.MockEnvironment;
import specloop.change.Git;
import specloop.delivery.Build;
import specloop.delivery.Build.Status;
import specloop.delivery.Coverage;
import specloop.harness.Agent;
import specloop.harness.AgentStoppedException;
import specloop.harness.Limits;
import specloop.model.Provider;
import specloop.model.ScriptedModel;
import specloop.requirements.Store;
import specloop.runs.Runs;
import specloop.runs.Start;
import specloop.runs.Steps;

/** What matters most: nothing is called ready that is not, and nothing is lost when a run stops. */
@DisabledOnOs(OS.WINDOWS)
class BuildTest {

    static final String FINDING = """
            {"findings":[{"file":"a-test.txt","line":1,"problem":"Broken","example":"E","mustFix":true}]}""";

    @TempDir Path project;
    @TempDir Path home;
    Git git;
    RoleScripts scripts;
    String test = "true";

    @BeforeEach
    void setUp() throws IOException {
        git = new Git(project);
        git.run("init", "--quiet", "--initial-branch=main");
        git.run("config", "user.name", "Ada");
        git.run("config", "user.email", "ada@example.com");
        approve("## Greet\n\n- Prints Hello\n- Ends with 0\n");
        scripts = new RoleScripts(home);
    }

    void approve(String draft) throws IOException {
        Files.writeString(project.resolve(Store.DRAFT), draft);
        new Store(project).approve();
    }

    static Function<List<Message>, ChatResponse> write(String path, String content) {
        return c -> callTool("write_file", new JsonHelper().toJson(Map.of("path", path, "content", content)));
    }

    static List<Function<List<Message>, ChatResponse>> writes(String path, String content) {
        return List.of(write(path, content), c -> answer("Done"));
    }

    static List<Function<List<Message>, ChatResponse>> verdict(String verdict) {
        return List.of(c -> callTool("report_verdicts",
                "{\"verdicts\":[{\"number\":1,\"verdict\":\"" + verdict + "\",\"reason\":\"R\"}]}"), c -> answer("Ok"));
    }

    static List<Function<List<Message>, ChatResponse>> finds(String findings) {
        return List.of(c -> callTool("report_findings", findings), c -> answer("One"));
    }

    Build.Result build(Build.Job job) throws IOException {
        return new Build(scripts.steps(), test, Duration.ofSeconds(20), q -> true).run(job);
    }

    Build.Job job() throws IOException {
        return Build.prepare(project, "1", null, "");
    }

    void assertUntouched() {
        assertEquals("", git.run("status", "--porcelain"));
        assertEquals("main", git.run("branch", "--show-current"));
        assertEquals(1, git.run("worktree", "list").lines().count());
    }

    static final String IDS = "REQ-001.1 REQ-001.2";

    @Test
    void sendsConfirmedProblemsBackAndReviewsAgain() throws IOException {
        scripts.developer(writes("a-test.txt", IDS));
        scripts.bugReviewer(finds(FINDING));
        scripts.verifier(verdict("CONFIRMED"));
        scripts.developer(writes("a-test.txt", IDS + " fixed"));
        var result = build(job());
        assertEquals(Status.READY, result.status());
        assertEquals(1, result.fixes());
        assertTrue(scripts.asked("Fix them:\n- a-test.txt:1 (bug reviewer) Broken"));
        assertEquals(IDS + " fixed", git.run("show", "specloop/1:a-test.txt"));
        assertUntouched();
    }

    @Test
    void dropsFalseAlarmsAndShowsWhatIsUncertain() throws IOException {
        scripts.developer(writes("a-test.txt", IDS));
        scripts.bugReviewer(finds(FINDING));
        scripts.verifier(verdict("WRONG"));
        var result = build(job());
        assertEquals(Status.READY, result.status());
        assertEquals(List.of(), result.notes());

        git.run("branch", "-D", "specloop/1");
        scripts = new RoleScripts(home.resolve("2"));
        scripts.developer(writes("a-test.txt", IDS));
        scripts.bugReviewer(finds(FINDING));
        scripts.verifier(verdict("UNCERTAIN"));
        result = build(job());
        assertEquals(Status.READY, result.status());
        assertEquals("Broken", result.notes().getFirst().finding().problem());
    }

    @Test
    void doesNotReviewWhatFailsTheChecks() throws IOException {
        test = "false";
        for (int i = 0; i < 4; i++) {
            scripts.developer(writes("a-test.txt", "REQ-001.1 REQ-007_7 " + i));
        }
        var result = build(job());
        assertEquals(Status.PROBLEMS_LEFT, result.status());
        assertEquals(3, result.fixes());
        assertTrue(result.problems().getFirst().startsWith("No test names REQ-001.2"));
        assertTrue(result.problems().getLast().startsWith("The tests fail"));
        assertFalse(scripts.asked("You review a change"));
    }

    @Test
    void stopsWhenTheDeveloperChangesNothing() throws IOException {
        var result = build(job());
        assertEquals(Status.PROBLEMS_LEFT, result.status());
        assertEquals("", git.run("branch", "--list", "specloop/*"));
        assertUntouched();
    }

    @Test
    void theDeveloperCannotChangeTheRequirements() throws IOException {
        scripts.developer(List.of(write("a-test.txt", IDS), write("./requirements.md", "# Requirements"), c -> {
            assertTrue(lastResult(c).contains("Only the person"));
            return answer("Done");
        }));
        assertEquals(Status.READY, build(job()).status());
        assertEquals("a-test.txt", git.run("diff", "--name-only", "main", "specloop/1"));
    }

    @Test
    void theVerifierWorksInACopyThatIsThrownAway() throws IOException {
        scripts.developer(writes("a-test.txt", IDS));
        scripts.bugReviewer(finds(FINDING));
        scripts.verifier(List.of(write("a-test.txt", "changed"), c -> callTool("run_tests", "{}"),
                verdict("WRONG").getFirst(), c -> answer("Ok")));
        assertEquals(Status.READY, build(job()).status());
        assertEquals(IDS, git.run("show", "specloop/1:a-test.txt"));
        assertUntouched();
    }

    @Test
    void refusesAnswersThatCannotBeRight() throws IOException {
        scripts.developer(writes("a-test.txt", IDS));
        scripts.bugReviewer(List.of(c -> callTool("report_findings", FINDING.replace("a-test", "made-up")), c -> {
            assertTrue(lastResult(c).startsWith("Error:"));
            return callTool("report_findings", FINDING);
        }, c -> answer("One")));
        scripts.verifier(List.of(c -> callTool("report_verdicts", "{\"verdicts\":[]}"), c -> {
            assertTrue(lastResult(c).contains("exactly one verdict"));
            return verdict("WRONG").getFirst().apply(c);
        }, c -> answer("Ok")));
        assertEquals(Status.READY, build(job()).status());
    }

    @Test
    void goesOnFromEarlierWorkAfterTheRequirementsChanged() throws IOException {
        scripts.developer(writes("a-test.txt", IDS));
        build(job());
        approve(Files.readString(project.resolve(Store.APPROVED)).replace("Prints Hello", "Prints Hi"));
        scripts = new RoleScripts(home.resolve("2"));
        scripts.developer(writes("a-test.txt", "REQ-001.3 REQ-001.2"));
        var result = build(Build.prepare(project, "2", "specloop/1", "Shorter names"));
        assertEquals(Status.READY, result.status());
        assertTrue(scripts.asked("The person who will merge this says: Shorter names"));
        assertTrue(scripts.asked("REQ-001.1 is no longer a requirement (it said: Prints Hello)"));
        git.run("merge", "--quiet", "specloop/2");
        assertEquals(List.of(), Coverage.of(project).problems(new Store(project).approved()));
        assertThrows(IllegalArgumentException.class, this::job); // Nothing left to build.
    }

    @Test
    void theSpendingLimitIsForAllAgentsTogether() throws IOException {
        scripts.developer(writes("a-test.txt", IDS));
        scripts.dollarsPerCall = 0.3; // Of 1 dollar, so the fifth call must not happen.
        assertThrows(AgentStoppedException.class, () -> build(job()));
        assertEquals(4, scripts.steps().calls());
    }

    /** Plays the demo, but fails at one call. */
    private static final class Failing implements ChatModel {
        private final ScriptedModel script;
        private final int failAt;
        private final Throwable failure;
        private int calls;

        Failing(ScriptedModel script, int failAt, Throwable failure) {
            this.script = script;
            this.failAt = failAt;
            this.failure = failure;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            if (++calls == failAt) {
                if (failure instanceof Error e) {
                    throw e;
                }
                throw (RuntimeException) failure;
            }
            return script.call(prompt);
        }

        @Override
        public org.springframework.ai.chat.prompt.ChatOptions getOptions() {
            return script.getOptions();
        }
    }

    Build.Result part(Runs runs, String id, Build.Job job, ChatModel model) throws IOException {
        var start = new Start(Start.Command.BUILD, job.root().toString(), "", Provider.GEMINI, "m", true, "true", 1,
                job.branch(), job.base(), null);
        try (var log = runs.all().stream().anyMatch(r -> r.id().equals(id)) ? runs.reopen(id) : runs.create(id, start)) {
            var steps = new Steps(log, (instructions, tools, stepLog, dollars) ->
                    new Agent(model, instructions, tools, new Limits(20, dollars), u -> 0, stepLog, stepLog), 1, n -> {});
            return new Build(steps, "true", Duration.ofSeconds(20), q -> true).run(job);
        }
    }

    /** Stops at every possible place, both politely and as if the program was killed. */
    @Test
    void goesOnFromAnywhere() throws IOException {
        var runs = new Runs(new MockEnvironment().withProperty("specloop.home", home.resolve("r").toString()));
        String expected = null;
        for (int stopAt = 0; stopAt <= 17; stopAt++) {
            for (var failure : List.of(new IllegalStateException("quota used up"), new Error("killed"))) {
                String id = stopAt + (failure instanceof Error ? "-1" : "-0");
                var job = Build.prepare(project, id, null, "");
                if (stopAt > 0) {
                    int at = stopAt;
                    Class<? extends Throwable> kind = failure instanceof Error ? Error.class : AgentStoppedException.class;
                    assertThrows(kind,
                            () -> part(runs, id, job, new Failing(ScriptedModel.buildDemo(), at, failure)));
                    assertEquals(stopAt - 1, runs.get(id).replies());
                }
                var result = part(runs, id, job, ScriptedModel.buildDemo().skip(runs.all().stream()
                        .filter(r -> r.id().equals(id)).mapToLong(Runs.Run::replies).sum()));
                assertEquals(Status.READY, result.status(), id);
                assertEquals(1, result.fixes(), id);
                String tree = git.run("rev-parse", job.branch() + "^{tree}");
                expected = expected == null ? tree : expected;
                assertEquals(expected, tree, id);
                assertUntouched();
            }
        }
    }

    @Test
    void findsTheIdsInTestsOnly() throws IOException {
        Files.createDirectories(project.resolve("src/test"));
        Files.writeString(project.resolve("src/test/A.java"), "void refuses_REQ_001_2() // REQ-001.10\nREQ-0011.1x");
        Files.writeString(project.resolve("Latest.java"), "REQ-001.1");
        Files.writeString(project.resolve("PagesTest.java"), "xREQ-001.1");
        git.run("add", "--all");
        assertEquals(Map.of("REQ-001.2", List.of("src/test/A.java:1"), "REQ-001.10", List.of("src/test/A.java:1"),
                "REQ-0011.1", List.of("src/test/A.java:2")), Coverage.of(project).places());
    }
}
