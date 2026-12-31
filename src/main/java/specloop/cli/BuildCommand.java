package specloop.cli;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import specloop.delivery.Build;
import specloop.epic.Epic;
import specloop.requirements.Store;
import specloop.runs.Runs;
import specloop.runs.Start;
import specloop.runs.Steps;

@Command(name = "build", mixinStandardHelpOptions = true,
        description = "Turn the approved requirements into reviewed code, on a branch of its own.")
final class BuildCommand implements Callable<Integer> {

    @Parameters(index = "0", description = "A git repository with approved requirements.")
    Path folder;

    @Parameters(index = "1", arity = "0..1", defaultValue = "",
            description = "With --from: what to change in that work, in quotes.")
    String comment;

    @Option(names = "--from", description = "Go on from the branch of an earlier build. Its work is kept, and "
            + "brought in line with your comment and the approved requirements.")
    String from;

    @Option(names = "--test", required = true, description = "The command that runs the project's tests, such "
            + "as \"./mvnw test\". In a new project, the developer creates what it needs.")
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

    BuildCommand(Worker worker, Runs runs) {
        this.worker = worker;
        this.runs = runs;
    }

    @Override
    public Integer call() {
        try {
            Epic.refuse(folder);
            limits.of(options.provider);
            if (demo && from != null) {
                throw new IllegalArgumentException("The stand-in cannot play --from. It has just one script.");
            }
            String id = runs.newId();
            var job = Build.prepare(folder, id, from, comment);
            if (new Store(job.root()).hasDraft()) {
                System.out.println("Your draft is not approved yet, so this builds the version before it.");
            }
            var start = new Start(Start.Command.BUILD, job.root().toString(), comment, options.provider,
                    options.model(), demo, test, testMinutes, job.branch(), job.base(), from);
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

    static void show(Build.Result result, Build.Job job, Steps steps) {
        show(result, job.branch(), steps);
    }

    static void show(Build.Result result, String branch, Steps steps) {
        System.out.println("\n===== result =====\n\n" + result.report());
        list("Still wrong:", result.problems());
        list("Not serious or not certain. Please look at these yourself:",
                result.notes().stream().map(note -> note.verdict() + " " + note).toList());
        System.out.println("\n" + switch (result.status()) {
            case READY -> "Ready for you: the tests pass, every point has a test, and the reviewers found "
                    + "nothing that must still be fixed.";
            case NOTHING_TO_DO -> "Nothing is broken.";
            case PROBLEMS_LEFT -> "NOT ready. The developer could not solve everything above.";
            case NOT_CHECKED -> "The tests were not run, so this work is NOT checked or reviewed.";
        });
        System.out.printf("Fixes: %d. Model calls: %d. Cost: $%.4f.%n", result.fixes(), steps.calls(), steps.spent());
        System.out.printf("""

                Your files are untouched. If the work changed anything, it is on this branch:
                  %1$s

                See it:     git diff HEAD...%1$s
                Merge it:   git merge %1$s
                Change it:  build <folder> --from %1$s "what to change" --test "..."
                Discard:    git branch -D %1$s
                """, branch);
    }

    static void list(String title, List<String> points) {
        if (!points.isEmpty()) {
            System.out.println("\n" + title);
            points.forEach(point -> System.out.println("\n- " + point));
        }
    }
}
