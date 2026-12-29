package specloop.model;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import java.util.Map;

/**
 * Who runs the model. OpenRouter and Ollama both offer an address that understands Claude's
 * message format, so {@link ClaudeModel} can talk to all three.
 */
public enum Provider {
    CLAUDE("Claude", "claude-opus-5-6"),
    OPENROUTER("OpenRouter", "z-ai/glm-5.3:free"),
    OLLAMA("Ollama", "gpt-oss:20b");

    final String label;
    private final String defaultModel;

    Provider(String label, String defaultModel) {
        this.label = label;
        this.defaultModel = defaultModel;
    }

    public String defaultModel() {
        return defaultModel;
    }

    /**
     * Connects to the provider. Only Claude uses the {@code ANTHROPIC_...} settings, so a Claude
     * key is never sent to anybody else.
     */
    public AnthropicClient connect(Map<String, String> environment) {
        return switch (this) {
            case CLAUDE -> AnthropicOkHttpClient.fromEnv();
            case OPENROUTER -> {
                String key = environment.getOrDefault("OPENROUTER_API_KEY", "").strip();
                if (key.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Set OPENROUTER_API_KEY to your OpenRouter key first.");
                }
                yield AnthropicOkHttpClient.builder()
                        .baseUrl("https://openrouter.ai/api").authToken(key).build();
            }
            // Ollama runs on this computer and does not check the key, but one must be sent.
            case OLLAMA -> AnthropicOkHttpClient.builder()
                    .baseUrl("http://localhost:11434").authToken("ollama").build();
        };
    }

    /**
     * What one call cost, in dollars. A model whose price is unknown is refused, because the
     * spending limit could not stop it.
     */
    public double cost(String model, Usage usage) {
        return switch (this) {
            case CLAUDE -> Pricing.cost(model, usage);
            case OPENROUTER -> {
                if (!model.endsWith(":free")) {
                    throw new IllegalArgumentException("Only OpenRouter models whose name ends in "
                            + ":free can be used, because the price of others is not known here.");
                }
                yield 0;
            }
            case OLLAMA -> {
                if (model.endsWith("cloud")) {
                    throw new IllegalArgumentException("Ollama's cloud models do not run on this "
                            + "computer and may cost money. Choose a local one.");
                }
                yield 0;
            }
        };
    }
}
