package specloop.cli;

import java.io.PrintStream;
import picocli.CommandLine.Option;
import specloop.harness.Limits;
import specloop.model.Provider;

/** How far an agent may go, and how much of it to show. */
final class LimitOptions {

    private static final long MIN_CONTEXT = 2_000;

    @Option(names = "--max-calls", defaultValue = "40",
            description = "Stop an agent after this many model calls. Default: ${DEFAULT-VALUE}.")
    private int maxCalls;

    @Option(names = "--max-cost", description = "Stop after spending this many dollars, for all agents "
            + "of a run together. Default: 0.50, or 2.00 for build and review.")
    private Double maxCost;

    @Option(names = "--max-context", description = "When the conversation is longer than this many "
            + "tokens, the agent writes notes and goes on from those. Default: 100000, or 24000 for ollama.")
    private Long maxContext;

    @Option(names = "--trace", description = "Also show everything the tools return.")
    boolean trace;

    @Option(names = "--show-calls", description = "Print the full request and response of every model "
            + "call, and save them with the run. Your key is left out.")
    private boolean showCalls;

    /** Null unless the person wants to see the calls. */
    CallFiles calls() {
        return calls(System.out);
    }

    CallFiles calls(PrintStream out) {
        return showCalls ? new CallFiles(out) : null;
    }

    /** For all agents of a run that has several. */
    double total() {
        return maxCost != null ? maxCost : 2.00;
    }

    Limits of(Provider provider) {
        return of(provider, maxCost != null ? maxCost : 0.50);
    }

    Limits of(Provider provider, double maxDollars) {
        if (maxContext != null && maxContext < MIN_CONTEXT) {
            throw new IllegalArgumentException("--max-context must be at least " + MIN_CONTEXT + ".");
        }
        return new Limits(maxCalls, maxDollars, maxContext != null ? maxContext : provider.defaultContext());
    }
}
