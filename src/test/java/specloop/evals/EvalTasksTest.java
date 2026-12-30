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
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.util.JsonHelper;
import specloop.change.ChangeResult.Status;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.harness.Limits;
import specloop.harness.Transcript;
import specloop.model.ScriptedModel;

/** Checks the sample tasks themselves: a score means nothing if a task cannot be solved. */
@Execution(ExecutionMode.CONCURRENT)
class EvalTasksTest {

    static List<EvalTask> tasks() throws IOException {
        return EvalTask.load(Path.of("evals"));
    }

    static EvalRunner.Score run(EvalTask task, List<Function<List<Message>, ChatResponse>> steps) throws IOException {
        return new EvalRunner(question -> true).run(task,
                tools -> new Agent(new ScriptedModel(steps), "x", tools, new Limits(20, 1), usage -> 0,
                        AgentListener.SILENT, new Transcript()));
    }

    static Function<List<Message>, ChatResponse> write(String name, String content) {
        String input = new JsonHelper().toJson(java.util.Map.of("path", name, "content", content));
        return conversation -> callTool("write_file", input);
    }

    @ParameterizedTest
    @MethodSource("tasks")
    void acceptsTheKnownSolution(EvalTask task) throws IOException {
        var steps = new ArrayList<Function<List<Message>, ChatResponse>>();
        try (var files = Files.list(task.solution())) {
            for (Path file : files.toList()) {
                steps.add(write(file.getFileName().toString(), Files.readString(file)));
            }
        }
        steps.add(conversation -> answer("Done"));
        var score = run(task, steps);
        assertEquals(Status.PASSED, score.result().status(), score.result().details());
        assertTrue(score.solved(), score.hiddenOutput());
    }

    @ParameterizedTest
    @MethodSource("tasks")
    void rejectsWorkThatDoesNotSolveIt(EvalTask task) throws IOException {
        var score = run(task, List.of(write("Unrelated.txt", "Nothing"), conversation -> answer("Done")));
        assertFalse(score.solved());
    }
}
