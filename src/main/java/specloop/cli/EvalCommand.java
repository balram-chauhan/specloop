package specloop.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import specloop.change.ChangeRun;
import specloop.evals.AnalystEval;
import specloop.evals.AnalystTask;
import specloop.evals.BuildEval;
import specloop.evals.EvalRunner;
import specloop.evals.EvalTask;
import specloop.evals.ReviewEval;
import specloop.evals.ReviewTask;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.model.Models;
import specloop.requirements.AnalystRun;
import specloop.runs.Runs;
import specloop.runs.Start;
import specloop.runs.Steps;

@Command(name = "eval", mixinStandardHelpOptions = true,
        description = "Score an agent on sample tasks with known outcomes.")
final class EvalCommand implements Callable<Integer> {

    enum Role { developer, analyst, reviewers, build }

    /** One attempt at one task, whichever agent made it. */
    private record Outcome(boolean solved, int calls, double dollars, String note, String report, String reason) {}

    /** Creates agents for one attempt. Some agents work alone, others in steps. */
    private record Agents(Function<String, Function<List<?>, Agent>> single, Steps steps) {}

    private interface Task {
        String name();

        String text();

        Outcome attempt(Agents agents) throws IOException;
    }

    @Option(names = "--agent", defaultValue = "developer",
            description = "Which one: ${COMPLETION-CANDIDATES}. With build, all of them work together. "
                    + "Default: ${DEFAULT-VALUE}.")
    Role role;

    @Option(names = "--single", description = "With --agent reviewers: use one reviewer for everything and no "
            + "verifier, to compare.")
    boolean single;

    @Option(names = "--tasks", description = "Folder with the tasks. Default: evals, or the folder in it "
            + "with the name of the agent.")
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
                tasks = Path.of("evals", role == Role.developer ? "" : role.name());
            }
            if (!Files.isDirectory(tasks)) {
                throw new IllegalArgumentException("There is no folder " + tasks + ". The sample tasks come with the "
                        + "source code of specloop, so run this in a copy of it, or use --tasks.");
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
                        // The log of a step instead of the one of the run.
                        var steps = new Steps(log, (instructions, tools, stepLog, left) ->
                                new Agent(model, instructions, tools, limitOptions.of(options.provider, left),
                                        pricing, limitOptions.trace ? AgentListener.both(stepLog,
                                                new Progress(System.out, true)) : stepLog, stepLog),
                                limitOptions.total(), name -> {});
                        outcome = task.attempt(new Agents(instructions -> tools -> new Agent(model, instructions,
                                tools, limitOptions.of(options.provider), pricing, listener, log), steps));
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
        var approver = new ConsoleApprover(new Scanner(System.in), System.out, yes);
        if (role == Role.reviewers) {
            return ReviewTask.load(tasks).stream().<Task>map(task -> new Reviewing(task, approver, single)).toList();
        }
        if (role == Role.build) {
            return EvalTask.load(tasks).stream().<Task>map(task -> new Building(task, approver)).toList();
        }
        var runner = new EvalRunner(approver);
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
        public Outcome attempt(Agents agents) throws IOException {
            var score = runner.run(task, agents.single().apply(ChangeRun.INSTRUCTIONS));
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
        public Outcome attempt(Agents agents) throws IOException {
            var score = AnalystEval.run(task, agents.single().apply(AnalystRun.INSTRUCTIONS));
            String problems = String.join("\n", score.problems());
            return new Outcome(score.problems().isEmpty(), score.calls(), score.dollars(), "",
                    problems + "\n" + score.draft(), "Not met: " + problems);
        }
    }

    private record Reviewing(ReviewTask task, ConsoleApprover approver, boolean single) implements Task {

        @Override
        public String name() {
            return task.name();
        }

        @Override
        public String text() {
            return single ? "one reviewer" : "all reviewers";
        }

        @Override
        public Outcome attempt(Agents agents) throws IOException {
            var score = ReviewEval.run(task, agents.steps(), approver, single);
            String mistakes = String.join("\n", score.mistakes());
            String found = score.found().stream().map(f -> f.verdict() + " " + f + "\n").collect(Collectors.joining());
            return new Outcome(score.mistakes().isEmpty(), agents.steps().calls(), agents.steps().spent(), "",
                    mistakes + "\n" + found, mistakes);
        }
    }

    private record Building(EvalTask task, ConsoleApprover approver) implements Task {

        @Override
        public String name() {
            return task.name();
        }

        @Override
        public String text() {
            return "";
        }

        @Override
        public Outcome attempt(Agents agents) throws IOException {
            long start = System.nanoTime();
            var score = BuildEval.run(task, agents.steps(), approver);
            return new Outcome(score.solved(), agents.steps().calls(), agents.steps().spent(),
                    "  fixes: %d  %d s".formatted(score.fixes(), (System.nanoTime() - start) / 1_000_000_000),
                    score.report(), score.reason());
        }
    }
}
