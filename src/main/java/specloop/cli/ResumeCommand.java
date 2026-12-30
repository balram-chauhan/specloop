package specloop.cli;

import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import specloop.runs.Runs;

@Command(name = "resume", mixinStandardHelpOptions = true,
        description = "Go on with a run that stopped early, with the same model and new limits.")
final class ResumeCommand implements Callable<Integer> {

    @Parameters(index = "0", arity = "0..1",
            description = "The run, as shown by the runs command. Default: the newest that can go on.")
    String id;

    @Mixin LimitOptions limits;

    @Option(names = "--yes", description = "Run the tests without asking first.")
    boolean yes;

    private final Worker worker;
    private final Runs runs;

    ResumeCommand(Worker worker, Runs runs) {
        this.worker = worker;
        this.runs = runs;
    }

    @Override
    public Integer call() {
        try {
            String chosen = id != null ? id : runs.all().stream()
                    .filter(Runs.Run::canContinue).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("There is no run to go on with."))
                    .id();
            var start = runs.get(chosen).start();
            limits.of(start.provider());
            var calls = limits.calls();
            var model = worker.connect(start, calls);
            try (var log = runs.reopen(chosen)) {
                System.out.println("Going on with: " + RunsCommand.describe(start));
                return worker.work(log, model, calls, limits, yes);
            }
        } catch (Exception e) {
            System.err.println(Problems.explain(e));
            return 1;
        }
    }
}
