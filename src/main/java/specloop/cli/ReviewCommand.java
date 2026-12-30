package specloop.cli;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import specloop.change.Git;
import specloop.requirements.Store;
import specloop.review.Judged;
import specloop.review.Judged.Verdict;
import specloop.runs.Runs;
import specloop.runs.Start;
import specloop.runs.Steps;

@Command(name = "review", mixinStandardHelpOptions = true,
        description = "Let the reviewers look at any change that is committed. Changes nothing.")
final class ReviewCommand implements Callable<Integer> {

    @Parameters(index = "0", description = "A folder that is a git repository.")
    Path folder;

    @Option(names = "--since", required = true,
            description = "Review everything after this branch or commit, such as main or HEAD~1.")
    String since;

    @Option(names = "--test", description = "The command that runs the project's tests. With it, the verifier "
            + "can write a test to see whether a problem is real.")
    String test;

    @Option(names = "--test-minutes", defaultValue = "10",
            description = "Stop the tests after this long. Default: ${DEFAULT-VALUE}.")
    int testMinutes;

    @Option(names = "--yes", description = "Run the tests without asking first.")
    boolean yes;

    @Mixin ModelOptions options;

    @Mixin LimitOptions limits;

    private final Worker worker;
    private final Runs runs;

    ReviewCommand(Worker worker, Runs runs) {
        this.worker = worker;
        this.runs = runs;
    }

    @Override
    public Integer call() {
        try {
            limits.of(options.provider);
            Path root = new Store(folder).root();
            var git = new Git(root);
            // Where the two parted, so that newer work on the other branch does not look like a change.
            String base = git.run("merge-base", since, "HEAD");
            var start = new Start(Start.Command.REVIEW, root.toString(), "everything since " + since,
                    options.provider, options.model(), false, test, testMinutes, null, base,
                    git.run("rev-parse", "HEAD"));
            var calls = limits.calls();
            var model = worker.connect(start, calls);
            try (var log = runs.create(runs.newId(), start)) {
                return worker.work(log, model, calls, limits, yes);
            }
        } catch (Exception e) {
            System.err.println(Problems.explain(e));
            return 1;
        }
    }

    static void show(List<Judged> found, Steps steps) {
        System.out.println("\n===== result =====");
        BuildCommand.list("Must be fixed:", texts(found.stream().filter(Judged::mustBeFixed).toList()));
        BuildCommand.list("Confirmed, but not serious:", texts(found.stream()
                .filter(f -> f.verdict() == Verdict.CONFIRMED && !f.mustBeFixed()).toList()));
        BuildCommand.list("Not certain. Please look at these yourself:", texts(found.stream()
                .filter(f -> f.verdict() == Verdict.UNCERTAIN).toList()));
        long wrong = found.stream().filter(f -> f.verdict() == Verdict.WRONG).count();
        System.out.printf("%n%s%d false alarm(s) dropped. Model calls: %d. Cost: $%.4f.%n",
                found.size() == wrong ? "No problems found. " : "", wrong, steps.calls(), steps.spent());
    }

    private static List<String> texts(List<Judged> found) {
        return found.stream().map(Judged::toString).toList();
    }
}
