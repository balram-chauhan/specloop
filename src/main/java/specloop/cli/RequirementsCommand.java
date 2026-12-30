package specloop.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import specloop.requirements.Changes;
import specloop.requirements.Draft;
import specloop.requirements.Requirements;
import specloop.requirements.Store;
import specloop.runs.Runs;
import specloop.runs.Start;

@Command(name = "requirements", mixinStandardHelpOptions = true,
        description = "Write or correct what a product should do. Nothing counts until you approve it.")
final class RequirementsCommand implements Callable<Integer> {

    @Parameters(index = "0", description = "A folder that is a git repository. It can be new.")
    Path folder;

    @Parameters(index = "1", arity = "0..1", description = "What you want, or what to correct, in quotes. "
            + "Leave it out after editing the draft yourself, to have it checked.")
    String request;

    @Option(names = "--show", description = "Only show the draft's changes and open questions.")
    boolean show;

    @Option(names = "--undo", description = "Go back to the version of the draft before this one.")
    boolean undo;

    @Option(names = "--discard", description = "Put the draft aside. What you approved stays as it is.")
    boolean discard;

    @Mixin ModelOptions options;

    @Mixin LimitOptions limits;

    @Option(names = "--demo", description = "Use a scripted stand-in. Free, needs no API key.")
    boolean demo;

    private final Worker worker;
    private final Runs runs;

    RequirementsCommand(Worker worker, Runs runs) {
        this.worker = worker;
        this.runs = runs;
    }

    @Override
    public Integer call() {
        try {
            var store = new Store(folder);
            if (undo || show || discard) {
                if (Stream.of(undo, show, discard).filter(on -> on).count() > 1 || request != null) {
                    throw new IllegalArgumentException("Use --undo, --show and --discard by themselves.");
                }
                if (discard) {
                    store.discard();
                    System.out.println("The draft is put aside.");
                    return 0;
                }
                var before = store.draft().requirements();
                if (undo) {
                    store.undo();
                }
                show(undo ? before : store.approved(), store.draft());
                return 0;
            }
            if (request != null && request.isBlank()) {
                throw new IllegalArgumentException("Say what you want between the quotes.");
            }
            if (request == null && !store.hasDraft()) {
                throw new IllegalArgumentException("There is no draft to check. Say what you want, in quotes.");
            }
            store.checkApprovedFile();
            store.draft(); // Finds a mistake in the file before any money is spent.
            limits.of(options.provider);
            var start = Start.simple(Start.Command.REQUIREMENTS, store.root().toString(),
                    request == null ? "" : request, options.provider, options.model(), demo);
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

    /** What changed since an earlier version, and what is still open. */
    static void show(Requirements before, Draft draft) throws IOException {
        String changes = Changes.between(before, draft.requirements());
        System.out.println("\n" + (changes.isEmpty() ? "The requirements did not change.\n" : "Changes:\n\n" + changes));
        list("Questions for you:", draft.questions());
        list("Assumptions:", draft.assumptions());
        System.out.println("""
                The draft is in %s. You can:
                  answer or correct it in words:  requirements <folder> "..."
                  edit the file yourself, then:   requirements <folder>
                  go back one version:            requirements <folder> --undo
                  accept it:                      approve <folder>""".formatted(Store.DRAFT));
    }

    static void list(String title, List<String> points) {
        if (!points.isEmpty()) {
            System.out.println(title);
            points.forEach(point -> System.out.println("  - " + point));
            System.out.println();
        }
    }
}
