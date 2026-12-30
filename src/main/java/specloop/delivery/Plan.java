package specloop.delivery;

import java.util.HashSet;
import java.util.List;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import specloop.runs.Answer;
import specloop.tools.PlainText;
import specloop.tools.ToolException;

/** How the architect wants the work to be done. */
public record Plan(String approach, List<Task> tasks) {

    private static final int MAX_TASKS = 6;

    public record Task(
            @ToolParam(description = "A few words, as for a commit message.") String title,
            @ToolParam(description = "What to build and where, for a developer who has not seen your thoughts.")
            String details,
            @ToolParam(description = "The ids of the points that this task fulfils, such as REQ-001.2.")
            List<String> points) {}

    /** The only way the architect can answer. */
    static final class PlanTool {

        private final List<String> open;
        private final Answer<Plan> answer;

        /** @param open the ids of the points that have to be in the plan */
        PlanTool(List<String> open, Answer<Plan> answer) {
            this.open = open;
            this.answer = answer;
        }

        @Tool(name = "save_plan", resultConverter = PlainText.class, description = "Saves the finished plan.")
        public String save(
                @ToolParam(description = "How the parts fit together, in a few sentences.") String approach,
                @ToolParam(description = "In the order in which they must be done. A small change needs only one.")
                List<Task> tasks) {
            if (tasks == null || tasks.isEmpty() || tasks.size() > MAX_TASKS) {
                throw new ToolException("A plan needs 1 to " + MAX_TASKS + " tasks.");
            }
            var missing = new HashSet<>(open);
            for (Task task : tasks) {
                if (task.title() == null || task.title().isBlank() || task.points() == null) {
                    throw new ToolException("Every task needs a title and a list of points.");
                }
                missing.removeAll(task.points());
            }
            if (!missing.isEmpty()) {
                throw new ToolException("No task fulfils " + String.join(", ", missing.stream().sorted().toList())
                        + ".");
            }
            answer.set(new Plan(approach == null ? "" : approach, tasks));
            return "Saved.";
        }
    }
}
