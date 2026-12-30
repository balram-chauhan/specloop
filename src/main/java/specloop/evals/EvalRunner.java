package specloop.evals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import org.springframework.util.FileSystemUtils;
import specloop.change.ChangeResult;
import specloop.change.ChangeRun;
import specloop.change.Git;
import specloop.harness.Agent;
import specloop.tools.Approver;
import specloop.tools.CommandRunner;

/**
 * Lets the agent do a task whose right outcome is known, and scores it. The checks in {@link
 * ChangeRun} judge one result. This judges the agent, so that you can tell whether another model or
 * other instructions make it better or worse.
 */
public final class EvalRunner {

    /** @param solved whether the hidden tests pass on what the agent delivered */
    public record Score(String task, boolean solved, ChangeResult result, String hiddenOutput) {}

    /** Java can run a source file directly, so the tasks need no build tool and no downloads. */
    static final String JAVA = "\"" + Path.of(System.getProperty("java.home"), "bin", "java") + "\"";
    static final Duration TIME_LIMIT = Duration.ofMinutes(1);

    private final Approver approver;

    public EvalRunner(Approver approver) {
        this.approver = approver;
    }

    public Score run(EvalTask task, Function<List<?>, Agent> newAgent) throws IOException {
        Path folder = Files.createTempDirectory("specloop-eval-");
        try {
            Path project = folder.resolve("project");
            FileSystemUtils.copyRecursively(task.project(), project);
            var git = new Git(project);
            git.run("init", "--quiet");
            git.run("add", "--all");
            git.commit("Start");

            var result = new ChangeRun(JAVA + " Tests.java", TIME_LIMIT, approver)
                    .run(project, task.task(), newAgent);
            if (result.branch() == null) {
                return new Score(task.name(), false, result, "");
            }
            git.run("checkout", "--quiet", result.branch());
            var hidden = runHidden(task, project);
            return new Score(task.name(), hidden.passed(), result, hidden.output());
        } finally {
            FileSystemUtils.deleteRecursively(folder);
        }
    }

    static CommandRunner.Result runHidden(EvalTask task, Path project) throws IOException {
        Files.copy(task.hidden().resolve("HiddenTests.java"), project.resolve("HiddenTests.java"),
                StandardCopyOption.REPLACE_EXISTING);
        return new CommandRunner(project, TIME_LIMIT).run(JAVA + " HiddenTests.java");
    }
}
