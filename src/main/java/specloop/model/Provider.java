package specloop.model;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import java.time.Duration;
import java.util.Map;

/**
 * Who runs the model. OpenRouter and Ollama both offer an address that understands Claude's
 * message format, so {@link ClaudeModel} serves all three. Gemini has its own format and class.
 */
public enum Provider {
    CLAUDE("Claude", "claude-opus-5-6"),
    GEMINI("Gemini", "gemini-3.5-flash-lite"),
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
     * Connects to a model. Only Claude uses the {@code ANTHROPIC_...} settings, so a Claude key is
     * never sent to anybody else.
     */
    public Model connect(String model, Map<String, String> environment) {
        return switch (this) {
            case CLAUDE -> new ClaudeModel(this, AnthropicOkHttpClient.fromEnv(), model);
            case GEMINI -> new GeminiModel(GeminiModel.ADDRESS,
                    key(environment, "GEMINI_API_KEY"), model, Duration.ofSeconds(3));
            case OPENROUTER -> new ClaudeModel(this, AnthropicOkHttpClient.builder()
                    .baseUrl("https://openrouter.ai/api")
                    .authToken(key(environment, "OPENROUTER_API_KEY")).build(), model);
            // Ollama runs on this computer and does not check the key, but one must be sent.
            case OLLAMA -> new ClaudeModel(this, AnthropicOkHttpClient.builder()
                    .baseUrl("http://localhost:11434").authToken("ollama").build(), model);
        };
    }

    private String key(Map<String, String> environment, String variable) {
        String key = environment.getOrDefault(variable, "").strip();
        if (key.isEmpty()) {
            throw new IllegalArgumentException(
                    "Set " + variable + " to your " + label + " key first.");
        }
        return key;
    }

    /**
     * What one call cost, in dollars. A model whose price is unknown is refused, because the
     * spending limit could not stop it.
     */
    public double cost(String model, Usage usage) {
        return switch (this) {
            // Google does not say whether a key is on the free plan, so count the paid price. On the
            // free plan the real cost is nothing.
            case CLAUDE, GEMINI -> Pricing.cost(model, usage);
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
