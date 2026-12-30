package specloop.evals;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.harness.Limits;
import specloop.harness.Transcript;
import specloop.model.ScriptedModel;

/** Checks the rules of each sample request on a good and on a bad result. */
class AnalystTasksTest {

    static List<AnalystTask> tasks() throws IOException {
        return AnalystTask.load(Path.of("evals/analyst"));
    }

    static List<String> problems(AnalystTask task, String result) throws IOException {
        String tool = task.request().isEmpty() && !Files.exists(task.folder().resolve("change")) ? "save_questions" : "save_requirements";
        String input = Files.readString(task.folder().resolve(result));
        return AnalystEval.run(task, tools -> new Agent(
                new ScriptedModel(List.of(c -> callTool(tool, input), c -> answer("Done"))), "x", tools,
                new Limits(5, 1), usage -> 0, AgentListener.SILENT, new Transcript())).problems();
    }

    @ParameterizedTest
    @MethodSource("tasks")
    void acceptsAGoodResult(AnalystTask task) throws IOException {
        assertEquals(List.of(), problems(task, "good.json"));
    }

    @ParameterizedTest
    @MethodSource("tasks")
    void rejectsABadResult(AnalystTask task) throws IOException {
        assertFalse(problems(task, "bad.json").isEmpty());
    }
}
