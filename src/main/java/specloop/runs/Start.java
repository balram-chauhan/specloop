package specloop.runs;

import specloop.model.Provider;

/**
 * What was asked for. It is the first line of a run's log, and enough to go on with the run later.
 *
 * @param folder the project, as a full path
 * @param task the question or the change
 * @param demo whether the scripted stand-in is used
 * @param test the command that runs the tests, or null if this is no {@code change}
 * @param branch where a change ends up, or null if this is no {@code change}
 * @param base the commit a change starts from, or null if this is no {@code change}
 */
public record Start(Command command, String folder, String task, Provider provider, String model,
        boolean demo, String test, int testMinutes, String branch, String base) {

    public enum Command {
        ASK,
        CHANGE,
        /** The analyst. An empty task means that it only checks. */
        REQUIREMENTS,
        /** One task of an eval. Its project is temporary, so it cannot be continued. */
        EVAL
    }

    /** A start without the parts that only {@code change} needs. */
    public static Start simple(Command command, String folder, String task, Provider provider, String model,
            boolean demo) {
        return new Start(command, folder, task, provider, model, demo, null, 0, null, null);
    }
}
