package specloop.cli;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import specloop.runs.Runs;
import specloop.runs.Start;

@Command(name = "ask", mixinStandardHelpOptions = true,
        description = "Answer a question about a code folder. Changes nothing.")
final class AskCommand implements Callable<Integer> {

    @Parameters(index = "0", description = "The folder to look at.")
    Path folder;

    @Parameters(index = "1", description = "Your question, in quotes.")
    String question;

    @Mixin ModelOptions options;

    @Mixin LimitOptions limits;

    @Option(names = "--demo", description = "Use a scripted stand-in. Free, needs no API key.")
    boolean demo;

    private final Worker worker;
    private final Runs runs;

    AskCommand(Worker worker, Runs runs) {
        this.worker = worker;
        this.runs = runs;
    }

    @Override
    public Integer call() {
        try {
            limits.of(options.provider);
            if (!folder.toFile().isDirectory()) {
                throw new IllegalArgumentException("There is no folder " + folder + ".");
            }
            var start = Start.simple(Start.Command.ASK, folder.toRealPath().toString(), question,
                    options.provider, options.model(), demo);
            var calls = limits.calls();
            var model = worker.connect(start, calls);
            try (var log = runs.create(runs.newId(), start)) {
                return worker.work(log, model, calls, limits, false);
            }
        } catch (Exception e) {
            System.err.println(Problems.explain(e));
            return 1;
        }
    }
}
