package specloop.model;

import org.springframework.ai.chat.metadata.Usage;

/**
 * Turns token counts into an estimated cost in US dollars. Prices are per million tokens, as listed
 * by Anthropic and Google in December 2026. Your bill is the authority, not this class.
 */
public record Pricing(double input, double cacheRead, double cacheWrite, double output) {

    private static final Pricing FREE = new Pricing(0, 0, 0, 0);

    /**
     * The cost of one call. A model whose price is unknown is refused, because the spending limit
     * could not stop it.
     */
    public static double cost(Provider provider, String model, Usage usage) {
        // Both providers count the tokens they remembered from earlier calls in the prompt.
        long read = orZero(usage.getCacheReadInputTokens());
        long written = orZero(usage.getCacheWriteInputTokens());
        long prompt = orZero(usage.getPromptTokens());
        // Gemini counts hidden reasoning only in the total, but charges for it.
        long output = Math.max(orZero(usage.getCompletionTokens()),
                orZero(usage.getTotalTokens()) - prompt);

        Pricing price = of(provider, model, prompt);
        return ((prompt - read - written) * price.input
                + read * price.cacheRead
                + written * price.cacheWrite
                + output * price.output) / 1_000_000;
    }

    private static Pricing of(Provider provider, String model, long prompt) {
        return switch (provider) {
            // Google does not say whether a key is on the free plan, so count the paid price. On
            // the free plan the real cost is nothing.
            case CLAUDE, GEMINI -> listed(model, prompt);
            case OPENROUTER -> {
                if (!model.endsWith(":free")) {
                    throw new IllegalArgumentException("Only OpenRouter models whose name ends in "
                            + ":free can be used, because the price of others is not known here.");
                }
                yield FREE;
            }
            case OLLAMA -> {
                if (model.endsWith("cloud")) {
                    throw new IllegalArgumentException("Ollama's cloud models do not run on this "
                            + "computer and may cost money. Choose a local one.");
                }
                yield FREE;
            }
        };
    }

    private static Pricing listed(String model, long prompt) {
        return switch (model) {
            case "claude-opus-5-6" -> new Pricing(4, 0.20, 5, 20);
            case "claude-sonnet-5-6" -> new Pricing(2, 0.10, 2.50, 10);
            // Dearer when the conversation is long.
            case "claude-haiku-5-5" -> prompt <= 100_000
                    ? new Pricing(0.10, 0.01, 0.125, 0.50)
                    : new Pricing(0.50, 0.05, 0.625, 2.50);
            case "gemini-3.5-flash-lite" -> new Pricing(0.30, 0.03, 0, 2.50);
            case "gemini-3.6-flash", "gemini-3.8-flash" -> new Pricing(1.50, 0.15, 0, 7.50);
            default -> throw new IllegalArgumentException("No price is known for " + model
                    + ", so its cost cannot be limited. Add it to Pricing.java.");
        };
    }

    private static long orZero(Number number) {
        return number == null ? 0 : number.longValue();
    }
}
