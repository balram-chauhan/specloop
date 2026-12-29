package specloop.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Scanner;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import specloop.change.ChangeResult;
import specloop.change.ChangeRun;
import specloop.harness.Agent;
import specloop.model.Models;
import specloop.model.ScriptedModel;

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

    @Option(names = "--demo", description = "Use a scripted stand-in. Free, needs no API key.")
    boolean demo;

    private final Models models;

    ChangeCommand(Models models) {
        this.models = models;
    }

    @Override
    public Integer call() {
        try {
            var pricing = options.pricing();
            var model = demo ? ScriptedModel.changeDemo() : models.connect(options.provider, options.model());
            var approver = new ConsoleApprover(new Scanner(System.in), System.out, yes);
            System.out.println("Running the tests once before the change.");
            var result = new ChangeRun(test, Duration.ofMinutes(testMinutes), approver)
                    .run(folder, task, tools -> new Agent(model, ChangeRun.INSTRUCTIONS, tools,
                            options.limits(), pricing, new Progress(System.out, options.trace)));
            show(result);
            return result.status() == ChangeResult.Status.PASSED ? 0 : 1;
        } catch (IOException e) {
            System.err.println("Could not work in " + folder + ": " + e.getMessage());
        } catch (RuntimeException e) {
            System.err.println(Problems.explain(e));
        }
        return 1;
    }

    private static void show(ChangeResult result) {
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
