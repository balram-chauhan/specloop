package specloop.evals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.util.FileSystemUtils;
import specloop.change.Git;
import specloop.delivery.Build;
import specloop.delivery.Coverage;
import specloop.harness.AgentStoppedException;
import specloop.requirements.Store;
import specloop.runs.Steps;
import specloop.tools.Approver;

/** Lets all agents build something from approved requirements, and scores it with hidden tests. */
public final class BuildEval {

    /**
     * @param solved whether the build was ready and the hidden tests pass
     * @param ready whether specloop itself called the work ready. If it did and the hidden tests fail,
     *     the checks and reviewers missed something
     */
    public record Score(boolean solved, boolean ready, int fixes, String report, String reason) {}

    private BuildEval() {}

    public static Score run(EvalTask task, Steps steps, Approver approver) throws IOException {
        Path folder = Files.createTempDirectory("specloop-eval-");
        try {
            Path project = folder.resolve("project");
            FileSystemUtils.copyRecursively(task.project(), project);
            var git = new Git(project);
            git.run("init", "--quiet");
            git.run("add", "--all");
            git.commit("Start");

            // If every point has a test already, the task is to repair something.
            String head = git.run("rev-parse", "HEAD");
            var requirements = new Store(project).approved();
            Build.Job job = Coverage.of(project).problems(requirements).isEmpty()
                    ? new Build.Job(project, head, "specloop/eval", head, "")
                    : Build.prepare(project, "eval", null, "");
            Build.Result result;
            try {
                result = new Build(steps, EvalRunner.JAVA + " Tests.java", EvalRunner.TIME_LIMIT, approver).run(job);
            } catch (AgentStoppedException e) {
                return new Score(false, false, 0, "It stopped early. " + e.getMessage(), e.getMessage());
            }
            boolean ready = result.status() == Build.Status.READY;
            if (!ready) {
                String problems = result.status() + ": " + String.join("\n", result.problems());
                return new Score(false, false, result.fixes(), result.report() + "\n" + problems, problems);
            }
            git.run("checkout", "--quiet", job.branch());
            var hidden = EvalRunner.runHidden(task, project);
            return new Score(hidden.passed(), true, result.fixes(), result.report(),
                    "Called ready, but the hidden tests fail:\n" + hidden.output());
        } finally {
            FileSystemUtils.deleteRecursively(folder);
        }
    }
}
