package specloop.evals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * One sample task. Its folder holds:
 *
 * <ul>
 *   <li>{@code task.txt}: what the agent is asked to do. A whole build has none: it gets the
 *       requirements in the project
 *   <li>{@code project/}: the project it starts from, with its own Tests.java
 *   <li>{@code hidden/}: HiddenTests.java, which decides the score. The agent never sees it
 *   <li>{@code solution/}: files that solve the task, used to check that the task itself is sound
 * </ul>
 */
public record EvalTask(String name, String task, Path project, Path hidden, Path solution) {

    public static List<EvalTask> load(Path folder) throws IOException {
        try (var entries = Files.list(folder)) {
            var folders = entries.filter(entry -> Files.exists(entry.resolve("hidden"))).sorted().toList();
            var tasks = new java.util.ArrayList<EvalTask>();
            for (Path each : folders) {
                tasks.add(new EvalTask(each.getFileName().toString(),
                        Files.exists(each.resolve("task.txt"))
                                ? Files.readString(each.resolve("task.txt")).strip() : "",
                        each.resolve("project"), each.resolve("hidden"), each.resolve("solution")));
            }
            return tasks;
        }
    }
}
