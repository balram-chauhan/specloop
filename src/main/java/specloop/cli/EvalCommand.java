package specloop.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import specloop.change.ChangeRun;
import specloop.evals.EvalRunner;
import specloop.evals.EvalTask;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.model.Models;

@Command(name = "eval", mixinStandardHelpOptions = true,
        description = "Score the developer agent on sample tasks with known outcomes.")
final class EvalCommand implements Callable<Integer> {

    @Option(names = "--tasks", defaultValue = "evals", description = "Folder with the tasks. Default: ${DEFAULT-VALUE}.")
    Path tasks;

    @Option(names = "--only", description = "Run just the tasks whose name contains this.")
    String only = "";

    @Option(names = "--repeat", defaultValue = "1",
            description = "Run each task this often, as an agent's results vary. Default: ${DEFAULT-VALUE}.")
    int repeat;

    @Option(names = "--yes", description = "Run the tests without asking first.")
    boolean yes;

    @Mixin ModelOptions options;

    private final Models models;

    EvalCommand(Models models) {
        this.models = models;
    }

    @Override
    public Integer call() {
        try {
            List<EvalTask> chosen = EvalTask.load(tasks).stream()
                    .filter(task -> task.name().contains(only)).toList();
            if (chosen.isEmpty()) {
                System.err.println("There are no such tasks in " + tasks + ".");
                return 1;
            }
            var pricing = options.pricing();
            var model = models.connect(options.provider, options.model());
            var runner = new EvalRunner(new ConsoleApprover(new Scanner(System.in), System.out, yes));

            int solved = 0;
            int runs = 0;
            double dollars = 0;
            System.out.printf("%s, %d task(s), %d time(s) each%n", options.model(), chosen.size(), repeat);
            for (EvalTask task : chosen) {
                for (int i = 0; i < repeat; i++) {
                    var score = runner.run(task, tools -> new Agent(model, ChangeRun.INSTRUCTIONS, tools,
                            options.limits(), pricing,
                            options.trace ? new Progress(System.out, true) : AgentListener.SILENT));
                    var result = score.result();
                    runs++;
                    solved += score.solved() ? 1 : 0;
                    dollars += result.dollars();
                    System.out.printf("%-7s %-24s %2d calls  $%.4f  own tests: %s%n",
                            score.solved() ? "solved" : "FAILED", score.task(), result.calls(),
                            result.dollars(), result.status().name().toLowerCase().replace('_', ' '));
                    if (!score.solved()) {
                        String reason = result.branch() == null ? result.report() : score.hiddenOutput();
                        System.out.println(reason.lines().limit(4).toList().stream()
                                .map(line -> "          " + line).reduce((a, b) -> a + "\n" + b).orElse(""));
                    }
                }
            }
            System.out.printf("%nSolved %d of %d (%.0f%%), $%.4f in total%n",
                    solved, runs, 100.0 * solved / runs, dollars);
            return 0;
        } catch (IOException e) {
            System.err.println("Could not run the tasks in " + tasks + ": " + e.getMessage());
        } catch (RuntimeException e) {
            System.err.println(Problems.explain(e));
        }
        return 1;
    }
}
