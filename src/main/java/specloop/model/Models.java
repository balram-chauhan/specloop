package specloop.model;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.google.genai.Client;
import com.google.genai.errors.ApiException;
import com.google.genai.types.HttpOptions;
import java.time.Duration;
import org.springframework.ai.anthropic.AnthropicCacheOptions;
import org.springframework.ai.anthropic.AnthropicCacheStrategy;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.core.env.Environment;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.stereotype.Component;

/**
 * Connects to a model. Spring AI puts every provider behind one interface, {@link ChatModel}, so the
 * rest of the program does not know which one is in use.
 */
@Component
public class Models {

    /** The longest reply we accept, in tokens. */
    private static final int MAX_OUTPUT = 16_000;

    private final Environment settings;

    public Models(Environment settings) {
        this.settings = settings;
    }

    public ChatModel connect(Provider provider, String model) {
        return switch (provider) {
            case CLAUDE -> claude(AnthropicOkHttpClient.fromEnv(), model, true);
            case GEMINI -> gemini(model);
            // These two understand Claude's message format. They get their own key, so a Claude key
            // is never sent to them.
            case OPENROUTER -> claude(AnthropicOkHttpClient.builder()
                    .baseUrl(settings.getProperty("specloop.openrouter.url", "https://openrouter.ai/api"))
                    .authToken(key("OPENROUTER_API_KEY")).build(), model, false);
            case OLLAMA -> claude(AnthropicOkHttpClient.builder()
                    .baseUrl(settings.getProperty("specloop.ollama.url", "http://localhost:11434"))
                    .authToken("ollama").build(), model, false);
        };
    }

    static ChatModel claude(AnthropicClient client, String model, boolean cache) {
        var options = AnthropicChatOptions.builder().model(model).maxTokens(MAX_OUTPUT);
        if (cache) {
            // Each call repeats the conversation. Caching makes the repeated part cheap.
            options.cacheOptions(AnthropicCacheOptions.builder()
                    .strategy(AnthropicCacheStrategy.CONVERSATION_HISTORY)
                    .cacheToolResults(true)
                    .build());
        }
        return AnthropicChatModel.builder()
                .anthropicClient(client)
                .anthropicClientAsync(client.async())
                .options(options.build())
                .build();
    }

    private ChatModel gemini(String model) {
        var client = Client.builder()
                .apiKey(key("GEMINI_API_KEY"))
                .httpOptions(HttpOptions.builder()
                        .baseUrl(settings.getProperty(
                                "specloop.gemini.url", "https://generativelanguage.googleapis.com"))
                        .timeout((int) Duration.ofMinutes(5).toMillis())
                        .build())
                .build();
        return GoogleGenAiChatModel.builder()
                .genAiClient(client)
                .options(GoogleGenAiChatOptions.builder().model(model).maxOutputTokens(MAX_OUTPUT).build())
                .retryTemplate(new RetryTemplate(patience()))
                .build();
    }

    /**
     * The free plan allows only a few calls a minute, so wait and try again when Google says it was
     * too many, or that it is overloaded. (The Claude library does this by itself.)
     */
    private RetryPolicy patience() {
        return RetryPolicy.builder()
                .maxRetries(3)
                .delay(Duration.ofMillis(settings.getProperty("specloop.retry-millis", Long.class, 8_000L)))
                .multiplier(2.5)
                .maxDelay(Duration.ofMinutes(1))
                .predicate(e -> e instanceof ApiException api && (api.code() == 429 || api.code() >= 500))
                .build();
    }

    private String key(String name) {
        String key = settings.getProperty(name, "").strip();
        if (key.isEmpty()) {
            throw new IllegalArgumentException("Set " + name + " first. The README explains how.");
        }
        return key;
    }
}
