package specloop.change;

import java.util.Set;

/**
 * @param branch where the work is, or null if nothing was changed
 * @param report what the agent said, or why it stopped
 * @param details the output of the tests if they failed
 */
public record ChangeResult(
        Status status, String branch, Set<String> files, String report, String details,
        int calls, double dollars) {

    public enum Status {
        /** The harness ran the tests itself, and they passed. */
        PASSED,
        FAILED,
        /** The tests were not allowed to run. */
        NOT_CHECKED,
        /** A limit was reached, or the model could not go on. */
        STOPPED,
        NOTHING_CHANGED
    }
}
