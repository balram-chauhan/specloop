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
import specloop.runs.Runs;
import specloop.runs.Start;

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

    @Mixin LimitOptions limitOptions;

    private final Models models;
    private final Runs runs;

    EvalCommand(Models models, Runs runs) {
        this.models = models;
        this.runs = runs;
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
            limitOptions.of(options.provider);
            var pricing = ModelOptions.pricing(options.provider, options.model());
            var calls = limitOptions.calls();
            var model = models.connect(options.provider, options.model(), calls);
            var runner = new EvalRunner(new ConsoleApprover(new Scanner(System.in), System.out, yes));

            int solved = 0;
            int attempts = 0;
            double dollars = 0;
            System.out.printf("%s, %d task(s), %d time(s) each%n", options.model(), chosen.size(), repeat);
            for (EvalTask task : chosen) {
                for (int i = 0; i < repeat; i++) {
                    EvalRunner.Score score;
                    String id = runs.newId();
                    var start = Start.simple(Start.Command.EVAL, task.name(), task.task(), options.provider,
                            options.model(), false);
                    try (var log = runs.create(id, start)) {
                        if (calls != null) {
                            calls.saveIn(log.folder());
                        }
                        var listener = limitOptions.trace
                                ? AgentListener.both(log, new Progress(System.out, true)) : log;
                        score = runner.run(task, tools -> new Agent(model, ChangeRun.INSTRUCTIONS, tools,
                                limitOptions.of(options.provider), pricing, listener, log));
                        log.end(true, (score.solved() ? "Solved. " : "Not solved. ") + score.result().report());
                    }
                    var result = score.result();
                    attempts++;
                    solved += score.solved() ? 1 : 0;
                    dollars += result.dollars();
                    System.out.printf("%-7s %-24s %2d calls  $%.4f  own tests: %s  (runs %s)%n",
                            score.solved() ? "solved" : "FAILED", score.task(), result.calls(),
                            result.dollars(), result.status().name().toLowerCase().replace('_', ' '), id);
                    if (!score.solved()) {
                        String reason = result.branch() == null ? result.report() : score.hiddenOutput();
                        System.out.println(reason.lines().limit(4).toList().stream()
                                .map(line -> "          " + line).reduce((a, b) -> a + "\n" + b).orElse(""));
                    }
                }
            }
            System.out.printf("%nSolved %d of %d (%.0f%%), $%.4f in total%n",
                    solved, attempts, 100.0 * solved / attempts, dollars);
            return 0;
        } catch (IOException e) {
            System.err.println("Could not run the tasks in " + tasks + ": " + e.getMessage());
        } catch (RuntimeException e) {
            System.err.println(Problems.explain(e));
        }
        return 1;
    }
}
