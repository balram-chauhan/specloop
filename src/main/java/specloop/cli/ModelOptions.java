package specloop.cli;

import java.util.function.ToDoubleFunction;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.Usage;
import picocli.CommandLine.Option;
import specloop.harness.Limits;
import specloop.model.Pricing;
import specloop.model.Provider;

/** The options that every command which uses a model has in common. */
final class ModelOptions {

    @Option(names = "--provider", defaultValue = "claude",
            description = "Who runs the model: claude, gemini, openrouter (free models) or ollama (on "
                    + "this computer). Default: ${DEFAULT-VALUE}.")
    Provider provider;

    @Option(names = "--model", description = "Defaults: claude-opus-5-6 for claude, "
            + "gemini-3.5-flash-lite for gemini, z-ai/glm-5.3:free for openrouter, gpt-oss:20b for ollama.")
    private String model;

    @Option(names = "--max-calls", defaultValue = "40",
            description = "Stop an agent after this many model calls. Default: ${DEFAULT-VALUE}.")
    private int maxCalls;

    @Option(names = "--max-cost", defaultValue = "0.50",
            description = "Stop an agent after spending this many dollars. Default: ${DEFAULT-VALUE}.")
    private double maxCost;

    @Option(names = "--trace", description = "Also show everything the tools return.")
    boolean trace;

    String model() {
        return model != null ? model : provider.defaultModel();
    }

    Limits limits() {
        return new Limits(maxCalls, maxCost);
    }

    /** Fails at once if the price of the model is not known. */
    ToDoubleFunction<Usage> pricing() {
        String name = model();
        Pricing.cost(provider, name, new DefaultUsage(0, 0));
        return usage -> Pricing.cost(provider, name, usage);
    }
}
