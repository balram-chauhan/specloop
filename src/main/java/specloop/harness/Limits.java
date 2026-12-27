package specloop.harness;

/**
 * Brakes for the loop. A model decides for itself when it is finished, so without these a confused
 * one could go on, and cost money, forever.
 *
 * @param maxCalls how often the model may be called for one task
 * @param maxDollars no new call starts once this much is spent. The call that crosses the line has
 *     already happened by then, so a run can end slightly above it
 */
public record Limits(int maxCalls, double maxDollars) {}
