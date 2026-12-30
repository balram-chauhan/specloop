package specloop.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.Callable;
import java.util.function.Function;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import specloop.change.ChangeRun;
import specloop.evals.AnalystEval;
import specloop.evals.AnalystTask;
import specloop.evals.EvalRunner;
import specloop.evals.EvalTask;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.model.Models;
import specloop.requirements.AnalystRun;
import specloop.runs.Runs;
import specloop.runs.Start;

@Command(name = "eval", mixinStandardHelpOptions = true,
        description = "Score an agent on sample tasks with known outcomes.")
final class EvalCommand implements Callable<Integer> {

    enum Role { developer, analyst }

    /** One attempt at one task, whichever agent made it. */
    private record Outcome(boolean solved, int calls, double dollars, String note, String report, String reason) {}

    private interface Task {
        String name();

        String text();

        Outcome attempt(Function<String, Function<List<?>, Agent>> agents) throws IOException;
    }

    @Option(names = "--agent", defaultValue = "developer",
            description = "Which one: ${COMPLETION-CANDIDATES}. Default: ${DEFAULT-VALUE}.")
    Role role;

    @Option(names = "--tasks", description = "Folder with the tasks. Default: evals, or evals/analyst.")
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
            if (tasks == null) {
                tasks = Path.of("evals", role == Role.analyst ? "analyst" : "");
            }
            List<Task> chosen = load().stream().filter(task -> task.name().contains(only)).toList();
            if (chosen.isEmpty()) {
                System.err.println("There are no such tasks in " + tasks + ".");
                return 1;
            }
            limitOptions.of(options.provider);
            var pricing = ModelOptions.pricing(options.provider, options.model());
            var calls = limitOptions.calls();
            var model = models.connect(options.provider, options.model(), calls);

            int solved = 0;
            int attempts = 0;
            double dollars = 0;
            System.out.printf("%s, %d task(s), %d time(s) each%n", options.model(), chosen.size(), repeat);
            for (Task task : chosen) {
                for (int i = 0; i < repeat; i++) {
                    Outcome outcome;
                    String id = runs.newId();
                    var start = Start.simple(Start.Command.EVAL, task.name(), task.text(), options.provider,
                            options.model(), false);
                    try (var log = runs.create(id, start)) {
                        if (calls != null) {
                            calls.saveIn(log.folder());
                        }
                        var listener = limitOptions.trace
                                ? AgentListener.both(log, new Progress(System.out, true)) : log;
                        outcome = task.attempt(instructions -> tools -> new Agent(model, instructions, tools,
                                limitOptions.of(options.provider), pricing, listener, log));
                        log.end(true, (outcome.solved() ? "Solved. " : "Not solved. ") + outcome.report());
                    }
                    attempts++;
                    solved += outcome.solved() ? 1 : 0;
                    dollars += outcome.dollars();
                    System.out.printf("%-7s %-24s %2d calls  $%.4f%s  (runs %s)%n",
                            outcome.solved() ? "solved" : "FAILED", task.name(), outcome.calls(),
                            outcome.dollars(), outcome.note(), id);
                    if (!outcome.solved()) {
                        outcome.reason().lines().limit(4).forEach(line -> System.out.println("          " + line));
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

    private List<Task> load() throws IOException {
        if (role == Role.analyst) {
            return AnalystTask.load(tasks).stream().<Task>map(Analysis::new).toList();
        }
        var runner = new EvalRunner(new ConsoleApprover(new Scanner(System.in), System.out, yes));
        return EvalTask.load(tasks).stream().<Task>map(task -> new Development(task, runner)).toList();
    }

    private record Development(EvalTask task, EvalRunner runner) implements Task {

        @Override
        public String name() {
            return task.name();
        }

        @Override
        public String text() {
            return task.task();
        }

        @Override
        public Outcome attempt(Function<String, Function<List<?>, Agent>> agents) throws IOException {
            var score = runner.run(task, agents.apply(ChangeRun.INSTRUCTIONS));
            var result = score.result();
            return new Outcome(score.solved(), result.calls(), result.dollars(),
                    "  own tests: " + result.status().name().toLowerCase().replace('_', ' '), result.report(),
                    result.branch() == null ? result.report() : score.hiddenOutput());
        }
    }

    private record Analysis(AnalystTask task) implements Task {

        @Override
        public String name() {
            return task.name();
        }

        @Override
        public String text() {
            return task.request();
        }

        @Override
        public Outcome attempt(Function<String, Function<List<?>, Agent>> agents) throws IOException {
            var score = AnalystEval.run(task, agents.apply(AnalystRun.INSTRUCTIONS));
            String problems = String.join("\n", score.problems());
            return new Outcome(score.problems().isEmpty(), score.calls(), score.dollars(), "",
                    problems + "\n" + score.draft(), "Not met: " + problems);
        }
    }
}
