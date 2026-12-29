package specloop.model;

/**
 * Turns {@link Usage} into an estimated cost in US dollars. Prices are per million tokens, as
 * listed by Anthropic and Google in December 2026. Your bill is the authority, not this class.
 */
public record Pricing(double input, double cacheRead, double cacheWrite, double output) {

    /** Prices for one call. Some models charge more when the conversation is long. */
    static Pricing of(String model, long totalInput) {
        return switch (model) {
            case "claude-opus-5-6" -> new Pricing(4, 0.20, 5, 20);
            case "claude-sonnet-5-6" -> new Pricing(2, 0.10, 2.50, 10);
            case "claude-haiku-5-5" -> totalInput <= 100_000
                    ? new Pricing(0.10, 0.01, 0.125, 0.50)
                    : new Pricing(0.50, 0.05, 0.625, 2.50);
            case "gemini-3.5-flash-lite" -> new Pricing(0.30, 0.03, 0, 2.50);
            case "gemini-3.6-flash", "gemini-3.8-flash" -> new Pricing(1.50, 0.15, 0, 7.50);
            default -> throw new IllegalArgumentException(
                    "No price is known for " + model + ", so its cost cannot be limited. "
                            + "Add it to Pricing.java.");
        };
    }

    public static double cost(String model, Usage usage) {
        Pricing price = of(model, usage.totalInput());
        return (usage.input() * price.input
                + usage.cacheRead() * price.cacheRead
                + usage.cacheWrite() * price.cacheWrite
                + usage.output() * price.output) / 1_000_000;
    }
}
