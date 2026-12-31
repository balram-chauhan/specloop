package specloop.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import specloop.change.Git;
import specloop.delivery.Build.Status;
import specloop.epic.Epic;
import specloop.maintenance.HandMade;
import specloop.maintenance.Maintenance;
import specloop.requirements.Store;
import specloop.runs.Runs;
import specloop.runs.Start;
import specloop.runs.Steps;

@Command(name = "maintain", mixinStandardHelpOptions = true,
        description = "Check that requirements, code and tests still fit together, and propose what to do if not.")
final class MaintainCommand implements Callable<Integer> {

    @Parameters(index = "0", description = "A git repository with approved requirements.")
    Path folder;

    @Option(names = "--check", description = "Only look, without any agent. Free, and changes nothing. The exit "
            + "code is 1 if the tests fail or do not fit with the requirements.")
    boolean check;

    @Option(names = "--since", description = "Compare all changes by hand after this commit with the "
            + "requirements. Default: where the last maintenance ended, or the last approval.")
    String since;

    @Option(names = "--test", required = true, description = "The command that runs the project's tests, and any "
            + "other checks you want.")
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

    MaintainCommand(Worker worker, Runs runs) {
        this.worker = worker;
        this.runs = runs;
    }

    @Override
    public Integer call() {
        try {
            Epic.refuse(folder);
            if (check) {
                return check();
            }
            limits.of(options.provider);
            String id = runs.newId();
            var job = Maintenance.prepare(folder, id, since);
            var start = new Start(Start.Command.MAINTAIN, job.root().toString(), "", options.provider,
                    options.model(), false, test, testMinutes, job.branch(), job.base(), job.since());
            var calls = limits.calls();
            var model = worker.connect(start, calls);
            try (var log = runs.create(id, start)) {
                return worker.work(log, model, calls, limits, yes);
            }
        } catch (Exception e) {
            System.err.println(Problems.explain(e));
            return 1;
        }
    }

    private int check() throws Exception {
        var store = new Store(folder);
        var git = new Git(store.root());
        String start = since != null ? git.run("merge-base", since, "HEAD") : HandMade.start(git);
        if (start == null) {
            throw new IllegalArgumentException("There are no approved requirements.");
        }
        var handMade = HandMade.between(git, start, "HEAD");
        BuildCommand.list("Made by hand, and not compared with the requirements yet:", handMade.titles());
        var problems = Maintenance.check(store.root(), test, Duration.ofMinutes(testMinutes));
        BuildCommand.list("Broken:", problems);
        System.out.println(problems.isEmpty() ? "\nThe tests pass, and every point has one."
                : "\nWithout --check, agents propose what to do.");
        return problems.isEmpty() ? 0 : 1;
    }

    /** @return the exit code: 0 if there is nothing to decide */
    static int show(Maintenance.Result result, Maintenance.Job job, Steps steps) throws IOException {
        BuildCommand.list("Compared with the requirements:", result.handMade());
        if (result.drafted()) {
            var store = new Store(job.root());
            RequirementsCommand.show(store.approved(), store.draft());
            System.out.printf("%nIf the code is what is wrong, use --discard and fix it, or let build --from do it.%n"
                    + "After you decided, run maintain again. The tests were not run yet.%n"
                    + "Model calls: %d. Cost: $%.4f.%n", steps.calls(), steps.spent());
            return 1;
        }
        if (result.repair().status() == Status.NOTHING_TO_DO) {
            System.out.printf("%nRequirements, code and tests fit together. Model calls: %d. Cost: $%.4f.%n",
                    steps.calls(), steps.spent());
            return 0;
        }
        BuildCommand.show(result.repair(), job.branch(), steps);
        return 1;
    }
}
