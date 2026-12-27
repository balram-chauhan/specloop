package specloop.model;

/**
 * Tokens used by one call. A token is a piece of text, often part of a word, and is what providers
 * charge for.
 *
 * @param input tokens read at the normal price
 * @param cacheRead tokens the provider remembered from an earlier call, much cheaper
 * @param cacheWrite tokens the provider stored for later calls, slightly dearer
 * @param output tokens the model wrote, including its hidden reasoning
 */
public record Usage(long input, long cacheRead, long cacheWrite, long output) {

    public static final Usage NONE = new Usage(0, 0, 0, 0);

    public long totalInput() {
        return input + cacheRead + cacheWrite;
    }
}
