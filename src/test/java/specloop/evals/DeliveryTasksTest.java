package specloop.evals;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import specloop.RoleScripts;
import specloop.review.Finding;
import specloop.review.Judged;
import specloop.review.Judged.Verdict;
import specloop.review.Reviewer;
import specloop.tools.CommandRunner;

/** Checks the sample tasks for the reviewers and for the whole flow. */
class DeliveryTasksTest {

    @TempDir Path home;

    static List<ReviewTask> reviews() throws IOException {
        return ReviewTask.load(Path.of("evals/reviewers"));
    }

    static List<EvalTask> builds() throws IOException {
        return EvalTask.load(Path.of("evals/build"));
    }

    static Judged found(String file, int line, Verdict verdict) {
        return new Judged(Reviewer.BUGS, new Finding(file, line, "p", "e", true), verdict, "");
    }

    @ParameterizedTest
    @MethodSource("reviews")
    void aReviewTaskIsSound(ReviewTask task) throws IOException {
        // Reviewers are told that the tests pass.
        for (Path project : List.of(task.before(), task.after())) {
            var result = new CommandRunner(project, EvalRunner.TIME_LIMIT).run(EvalRunner.JAVA + " Tests.java");
            assertTrue(result.passed(), result.output());
        }
        assertEquals(task.bugs().size(), task.mistakes(List.of()).size());
        assertEquals(task.bugs().size() + 1, task.mistakes(List.of(found("Other.java", 1, Verdict.CONFIRMED))).size());
        for (String bug : task.bugs()) {
            String[] place = bug.split("[ -]");
            int line = Integer.parseInt(place[1]);
            assertEquals(List.of(), task.mistakes(List.of(found(place[0], line, Verdict.CONFIRMED))));
            assertFalse(task.mistakes(List.of(found(place[0], line, Verdict.WRONG))).isEmpty());
        }
    }

    @ParameterizedTest
    @MethodSource("reviews")
    void aReviewTaskCanBeRun(ReviewTask task) throws IOException {
        var scripts = new RoleScripts(home);
        var score = ReviewEval.run(task, scripts.steps(), question -> true, false);
        assertEquals(task.bugs().isEmpty(), score.mistakes().isEmpty());
        // By the plain rules, which look for words such as path and command.
        assertEquals(task.name().matches("0[36].*"), scripts.asked("can this be misused"));
    }

    @ParameterizedTest
    @MethodSource("builds")
    void aBuildTaskAcceptsTheKnownSolution(EvalTask task) throws IOException {
        var developer = new ArrayList<Function<List<Message>, ChatResponse>>();
        try (var files = Files.list(task.solution())) {
            for (Path file : files.toList()) {
                developer.add(EvalTasksTest.write(file.getFileName().toString(), Files.readString(file)));
            }
        }
        developer.add(c -> answer("Done"));
        var scripts = new RoleScripts(home);
        scripts.developer(developer);
        var score = BuildEval.run(task, scripts.steps(), question -> true);
        assertTrue(score.solved(), score.reason());
    }

    @ParameterizedTest
    @MethodSource("builds")
    void aBuildTaskRejectsWorkThatOnlyNamesTheIds(EvalTask task) throws IOException {
        var scripts = new RoleScripts(home);
        scripts.developer(List.of(c -> callTool("write_file", """
                {"path":"Tests.java","content":"class Tests { public static void main(String[] a) {} }\\n\
                // REQ-001.1 REQ-001.2 REQ-001.3 REQ-002.1 REQ-002.2"}"""), c -> answer("Done")));
        assertFalse(BuildEval.run(task, scripts.steps(), question -> true).solved());
    }
}
