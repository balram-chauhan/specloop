package specloop.cli;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import specloop.change.ChangeResult;
import specloop.change.ChangeRun;
import specloop.runs.Runs;
import specloop.runs.Start;

@Command(name = "change", mixinStandardHelpOptions = true,
        description = "Make a small change to a project, on a branch of its own.")
final class ChangeCommand implements Callable<Integer> {

    @Parameters(index = "0", description = "A folder that is a git repository.")
    Path folder;

    @Parameters(index = "1", description = "What to change, in quotes.")
    String task;

    @Option(names = "--test", required = true,
            description = "The command that runs the project's tests, such as \"./mvnw test\".")
    String test;

    @Option(names = "--test-minutes", defaultValue = "10",
            description = "Stop the tests after this long. Default: ${DEFAULT-VALUE}.")
    int testMinutes;

    @Option(names = "--yes", description = "Run the tests without asking first.")
    boolean yes;

    @Mixin ModelOptions options;

    @Mixin LimitOptions limits;

    @Option(names = "--demo", description = "Use a scripted stand-in. Free, needs no API key.")
    boolean demo;

    private final Worker worker;
    private final Runs runs;

    ChangeCommand(Worker worker, Runs runs) {
        this.worker = worker;
        this.runs = runs;
    }

    @Override
    public Integer call() {
        try {
            limits.of(options.provider);
            String id = runs.newId();
            var job = ChangeRun.prepare(folder, task, id, folder);
            var start = new Start(Start.Command.CHANGE, job.root().toString(), task, options.provider,
                    options.model(), demo, test, testMinutes, job.branch(), job.base(), null);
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

    static void show(ChangeResult result) {
        System.out.println("\n" + result.report());
        if (!result.details().isEmpty()) {
            System.out.println("\n" + result.details());
        }
        System.out.println("\n" + switch (result.status()) {
            case PASSED -> "The tests pass.";
            case FAILED -> "The tests FAIL after this change. The output is above.";
            case NOT_CHECKED -> "The tests were not run, so the change is NOT checked.";
            case STOPPED -> "The agent stopped before it was done.";
            case NOTHING_CHANGED -> "Nothing was changed.";
        });
        if (result.branch() != null) {
            System.out.printf("""

                    Your files are untouched. The change is on its own branch:
                      %s
                    Files: %s

                    See it:    git diff HEAD...%s
                    Keep it:   git merge %s
                    Discard:   git branch -D %s
                    """, result.branch(), String.join(", ", result.files()),
                    result.branch(), result.branch(), result.branch());
        }
    }
}
