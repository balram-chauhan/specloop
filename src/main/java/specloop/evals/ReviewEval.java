package specloop.evals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.util.FileSystemUtils;
import specloop.change.Git;
import specloop.harness.AgentStoppedException;
import specloop.requirements.Store;
import specloop.review.Judged;
import specloop.review.Review;
import specloop.runs.Steps;
import specloop.tools.Approver;

/** Lets the reviewers look at a change with known bugs, or none, and scores what they find. */
public final class ReviewEval {

    /** @param mistakes bugs that were missed and false alarms. Empty if it did well */
    public record Score(List<String> mistakes, List<Judged> found) {}

    private ReviewEval() {}

    /** @param single true to use one reviewer for everything, without a verifier */
    public static Score run(ReviewTask task, Steps steps, Approver approver, boolean single) throws IOException {
        Path folder = Files.createTempDirectory("specloop-eval-");
        try {
            Path project = folder.resolve("project");
            FileSystemUtils.copyRecursively(task.before(), project);
            var git = new Git(project);
            git.run("init", "--quiet");
            git.run("add", "--all");
            git.commit("Before");
            FileSystemUtils.copyRecursively(task.after(), project);
            git.run("add", "--all");
            git.commit("After");

            var review = new Review(steps, EvalRunner.JAVA + " Tests.java", EvalRunner.TIME_LIMIT, approver);
            var subject = new Review.Subject(project, project, git.run("rev-parse", "HEAD~1"),
                    git.run("rev-parse", "HEAD"), new Store(project).approved(), List.of());
            try {
                var found = single ? review.runSingle(subject) : review.run(subject);
                return new Score(task.mistakes(found), found);
            } catch (AgentStoppedException e) {
                return new Score(List.of("It stopped early. " + e.getMessage()), List.of());
            }
        } finally {
            FileSystemUtils.deleteRecursively(folder);
        }
    }
}
