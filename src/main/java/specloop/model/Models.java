package specloop.model;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.http.Interceptor;
import com.google.genai.Client;
import com.google.genai.errors.ApiException;
import com.google.genai.errors.GenAiIOException;
import com.google.genai.types.ClientOptions;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import okhttp3.OkHttpClient;
import okio.Buffer;
import org.springframework.ai.anthropic.AnthropicCacheOptions;
import org.springframework.ai.anthropic.AnthropicCacheStrategy;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.core.env.Environment;
import org.springframework.core.retry.RetryListener;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryState;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.core.retry.Retryable;
import org.springframework.stereotype.Component;

/**
 * Connects to a model. Spring AI puts every provider behind one interface, {@link ChatModel}, so the
 * rest of the program does not know which one is in use.
 */
@Component
public class Models {

    /** The longest reply we accept, in tokens. */
    private static final int MAX_OUTPUT = 16_000;

    /** For Claude's library, which knows which failures pass and waits a little longer each time. */
    private static final int MAX_RETRIES = 6;

    private final Environment settings;

    public Models(Environment settings) {
        this.settings = settings;
    }

    /** @param wire sees every request and response, or null if nobody needs to */
    public ChatModel connect(Provider provider, String model, Wire wire) {
        return switch (provider) {
            case CLAUDE -> claude(AnthropicOkHttpClient.builder().fromEnv(), model, true, wire);
            case GEMINI -> gemini(model, wire);
            // These two understand Claude's message format. They get their own key, so a Claude key
            // is never sent to them.
            case OPENROUTER -> claude(AnthropicOkHttpClient.builder()
                    .baseUrl(settings.getProperty("specloop.openrouter.url", "https://openrouter.ai/api"))
                    .authToken(key("OPENROUTER_API_KEY")), model, false, wire);
            case OLLAMA -> claude(AnthropicOkHttpClient.builder()
                    .baseUrl(settings.getProperty("specloop.ollama.url", "http://localhost:11434"))
                    .authToken("ollama"), model, false, wire);
        };
    }

    private static ChatModel claude(AnthropicOkHttpClient.Builder connection, String model, boolean cache,
            Wire wire) {
        connection.maxRetries(MAX_RETRIES);
        if (wire != null) {
            connection.addInterceptor(Interceptor.syncOnly((next, request, options) -> {
                var body = new ByteArrayOutputStream();
                var copy = request.buffered();
                copy.body().ifPresent(b -> b.writeTo(body));
                wire.sent(withoutQuery(copy.url()), body.toString(StandardCharsets.UTF_8));
                var response = next.execute(copy, options).buffered();
                try {
                    wire.received(response.statusCode(),
                            new String(response.body().readAllBytes(), StandardCharsets.UTF_8));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                return response;
            }));
        }
        AnthropicClient client = connection.build();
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

    private ChatModel gemini(String model, Wire wire) {
        var connection = Client.builder()
                .apiKey(key("GEMINI_API_KEY"))
                .httpOptions(HttpOptions.builder()
                        .baseUrl(settings.getProperty(
                                "specloop.gemini.url", "https://generativelanguage.googleapis.com"))
                        .timeout((int) Duration.ofMinutes(5).toMillis())
                        // Google's library gives up after about 15 seconds, which is too soon for a
                        // limit per minute. So it tries once, and patient() does the waiting.
                        .retryOptions(HttpRetryOptions.builder().attempts(1).build())
                        .build());
        if (wire != null) {
            connection.clientOptions(ClientOptions.builder()
                    .customHttpClient(new OkHttpClient.Builder().addInterceptor(chain -> {
                        var body = new Buffer();
                        if (chain.request().body() != null) {
                            chain.request().body().writeTo(body);
                        }
                        wire.sent(withoutQuery(chain.request().url().toString()), body.readUtf8());
                        var response = chain.proceed(chain.request());
                        wire.received(response.code(), response.peekBody(Long.MAX_VALUE).string());
                        return response;
                    }).build())
                    .build());
        }
        var client = connection.build();
        return GoogleGenAiChatModel.builder()
                .genAiClient(client)
                .options(GoogleGenAiChatOptions.builder().model(model).maxOutputTokens(MAX_OUTPUT)
                        // What Google recommends. Left out, Spring AI would send 0.7.
                        .temperature(1.0)
                        .build())
                .retryTemplate(patient())
                .build();
    }

    /** Tries again after failures that pass by themselves. Claude's library has this built in. */
    private RetryTemplate patient() {
        var policy = RetryPolicy.builder()
                .maxRetries(3)
                .delay(Duration.ofMillis(settings.getProperty("specloop.retry-millis", Long.class, 8_000L)))
                .multiplier(2.5)
                .maxDelay(Duration.ofMinutes(1))
                .predicate(Models::willPass)
                .build();
        var template = new RetryTemplate(policy);
        template.setRetryListener(new RetryListener() {
            @Override
            public void beforeRetry(RetryPolicy policy, Retryable<?> call, RetryState state) {
                System.err.println("  Google was busy or could not be reached. Trying again.");
            }
        });
        return template;
    }

    /**
     * The free plan allows only a few calls a minute, and any service is overloaded or unreachable at
     * times. Waiting helps with those. It does not help with a wrong key or a limit for the whole day.
     */
    private static boolean willPass(Throwable e) {
        return switch (e) {
            // Spring AI wraps what went wrong in an exception of its own.
            case RuntimeException wrapped when wrapped.getClass() == RuntimeException.class
                    && wrapped.getCause() != null -> willPass(wrapped.getCause());
            case GenAiIOException _ -> true;
            case ApiException api -> api.code() == 408 || api.code() >= 500
                    || (api.code() == 429 && !ModelProblem.isDailyLimit(api));
            default -> false;
        };
    }

    /** Some services accept a key in the address, so leave out that part. */
    private static String withoutQuery(String url) {
        return url.split("\\?", 2)[0];
    }

    private String key(String name) {
        String key = settings.getProperty(name, "").strip();
        if (key.isEmpty()) {
            throw new IllegalArgumentException("Set " + name + " first. The README explains how.");
        }
        return key;
    }
}
