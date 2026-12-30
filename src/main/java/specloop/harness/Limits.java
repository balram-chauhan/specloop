package specloop.harness;

/**
 * Brakes for the loop. A model decides for itself when it is finished, so without these a confused
 * one could go on, and cost money, forever.
 *
 * @param maxCalls how often the model may be called for one task
 * @param maxDollars no new call starts once this much is spent. The call that crosses the line has
 *     already happened by then, so a run can end slightly above it
 * @param maxContext once the conversation is longer than this many tokens, the agent writes notes and
 *     goes on from those
 */
public record Limits(int maxCalls, double maxDollars, long maxContext) {

    public Limits(int maxCalls, double maxDollars) {
        this(maxCalls, maxDollars, 100_000);
    }
}
