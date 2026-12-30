package specloop.cli;

import java.util.function.ToDoubleFunction;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.Usage;
import picocli.CommandLine.Option;
import specloop.model.Pricing;
import specloop.model.Provider;

/** Which model to use. */
final class ModelOptions {

    @Option(names = "--provider", defaultValue = "claude",
            description = "Who runs the model: claude, gemini, openrouter (free models) or ollama (on "
                    + "this computer). Default: ${DEFAULT-VALUE}.")
    Provider provider;

    @Option(names = "--model", description = "Defaults: claude-opus-5-6 for claude, "
            + "gemini-3.5-flash-lite for gemini, z-ai/glm-5.3:free for openrouter, gpt-oss:20b for ollama.")
    private String model;

    String model() {
        return model != null ? model : provider.defaultModel();
    }

    /** Fails at once if the price of the model is not known. */
    static ToDoubleFunction<Usage> pricing(Provider provider, String model) {
        Pricing.cost(provider, model, new DefaultUsage(0, 0));
        return usage -> Pricing.cost(provider, model, usage);
    }
}
