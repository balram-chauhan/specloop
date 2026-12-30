package specloop.evals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import org.springframework.util.FileSystemUtils;
import specloop.change.Git;
import specloop.harness.Agent;
import specloop.harness.AgentStoppedException;
import specloop.maintenance.HandMade;
import specloop.requirements.AnalystRun;
import specloop.requirements.Markdown;
import specloop.requirements.Store;

/** Lets the analyst handle a sample request, and scores the draft with plain code. */
public final class AnalystEval {

    /**
     * @param problems the rules that were broken, or why the agent stopped. Empty if it did well
     * @param draft the result as a file
     */
    public record Score(List<String> problems, String draft, int calls, double dollars) {}

    private AnalystEval() {}

    public static Score run(AnalystTask task, Function<List<?>, Agent> newAgent) throws IOException {
        Path folder = Files.createTempDirectory("specloop-eval-");
        try {
            Path project = Files.createDirectory(folder.resolve("project"));
            if (Files.isDirectory(task.folder().resolve("project"))) {
                FileSystemUtils.copyRecursively(task.folder().resolve("project"), project);
            }
            var git = new Git(project);
            git.run("init", "--quiet");
            git.run("add", "--all", "--", ".", ":!" + Store.DRAFT);
            git.run("-c", "user.name=specloop", "-c", "user.email=specloop@localhost",
                    "commit", "--quiet", "--allow-empty", "--message", "Start");

            var store = new Store(project);
            var agent = new Agent[1];
            List<String> problems;
            try {
                Function<List<?>, Agent> remember = tools -> agent[0] = newAgent.apply(tools);
                Path change = task.folder().resolve("change");
                if (Files.isDirectory(change)) {
                    FileSystemUtils.copyRecursively(change, project);
                    git.run("add", "--all");
                    git.run("-c", "user.name=Ada", "-c", "user.email=ada@localhost", "commit", "--quiet", "--message",
                            Files.readString(task.folder().resolve("message.txt")).strip());
                    new AnalystRun(store).compare(HandMade.between(git, "HEAD~1", "HEAD").diff(), remember);
                } else {
                    new AnalystRun(store).run(task.request(), remember);
                }
                problems = task.broken(store.draft());
            } catch (AgentStoppedException e) {
                problems = List.of("It stopped early. " + e.getMessage());
            }
            return new Score(problems, Markdown.write(store.draft()), agent[0].calls(), agent[0].spent());
        } finally {
            FileSystemUtils.deleteRecursively(folder);
        }
    }
}
