package specloop.runs;

import specloop.model.Provider;

/**
 * What was asked for. It is the first line of a run's log, and enough to go on with the run later.
 *
 * @param folder the project, as a full path
 * @param task the question or the change
 * @param demo whether the scripted stand-in is used
 * @param test the command that runs the tests, or null if there is none
 * @param branch where the work ends up, or null if nothing is written
 * @param base the commit before the change, or null if there is no change
 * @param from for {@code build} and a part of an epic, a branch with earlier work, or null. For {@code review}, the commit to
 *     review. For {@code maintain}, the commit after which changes were not compared yet
 */
public record Start(Command command, String folder, String task, Provider provider, String model,
        boolean demo, String test, int testMinutes, String branch, String base, String from) {

    public enum Command {
        ASK,
        CHANGE,
        /** The analyst. An empty task means that it only checks. */
        REQUIREMENTS,
        /** How an epic is split into pull requests. */
        PLAN,
        /** Approved requirements to reviewed code. */
        BUILD,
        /** The same for one part of an epic. */
        PART,
        /** Whether requirements, code and tests still fit together. */
        MAINTAIN,
        /** Reviewers only. */
        REVIEW,
        /** One task of an eval. Its project is temporary, so it cannot be continued. */
        EVAL
    }

    /** A start without the parts that only some commands need. */
    public static Start simple(Command command, String folder, String task, Provider provider, String model,
            boolean demo) {
        return new Start(command, folder, task, provider, model, demo, null, 0, null, null, null);
    }
}
