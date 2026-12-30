package specloop.maintenance;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import specloop.change.Git;
import specloop.delivery.Build;
import specloop.delivery.Coverage;
import specloop.requirements.AnalystRun;
import specloop.requirements.Store;
import specloop.runs.Steps;
import specloop.tools.Approver;
import specloop.tools.CommandRunner;

/**
 * Finds out whether requirements, code and tests still fit together, and proposes what to do if not. It
 * only ever proposes: requirements as a draft to approve, code as a branch to merge.
 */
public final class Maintenance {

    /**
     * @param base the commit that is looked at
     * @param since the commit after which changes were not compared with the requirements yet
     * @param branch where a repair ends up
     */
    public record Job(Path root, String base, String since, String branch) {}

    /**
     * @param handMade the changes that were compared, one line each
     * @param drafted whether there is a draft to look at. Then nothing else was done yet
     * @param repair how the rest went, or null if there is a draft
     */
    public record Result(List<String> handMade, boolean drafted, Build.Result repair) {}

    private record Compared(boolean drafted) {}

    private final Steps steps;
    private final String testCommand;
    private final Duration testTimeLimit;
    private final Approver approver;

    public Maintenance(Steps steps, String testCommand, Duration testTimeLimit, Approver approver) {
        this.steps = steps;
        this.testCommand = testCommand;
        this.testTimeLimit = testTimeLimit;
        this.approver = approver;
    }

    /** @param since where to start comparing, or null for where the last time ended */
    public static Job prepare(Path project, String id, String since) throws IOException {
        var store = new Store(project);
        Build.checkReady(store);
        if (store.hasDraft()) {
            throw new IllegalArgumentException("There is a draft of the requirements that you have not decided on. "
                    + "Approve it, or put it aside with: requirements <folder> --discard");
        }
        var git = new Git(store.root());
        String start = since == null ? HandMade.start(git) : git.run("merge-base", since, "HEAD");
        return new Job(store.root(), git.run("rev-parse", "HEAD"), start, "specloop/" + id);
    }

    /** What a program can see for itself. Free, and changes nothing. Empty if all is well. */
    public static List<String> check(Path root, String testCommand, Duration testTimeLimit) throws IOException {
        var problems = new ArrayList<>(Coverage.of(root).problems(new Store(root).approved()));
        var tests = new CommandRunner(root, testTimeLimit).run(testCommand);
        if (!tests.passed()) {
            problems.add("The tests fail:\n" + tests.output());
        }
        return problems;
    }

    public Result run(Job job) throws IOException {
        var git = new Git(job.root());
        var handMade = HandMade.between(git, job.since(), job.base());
        // First the requirements. If a change was meant that way, a failing test may be what is out of date.
        if (!handMade.titles().isEmpty() && compare(job, handMade).drafted()) {
            HandMade.markCompared(git, job.base());
            return new Result(handMade.titles(), true, null);
        }
        HandMade.markCompared(git, job.base());
        var repair = new Build(steps, testCommand, testTimeLimit, approver)
                .run(new Build.Job(job.root(), job.base(), job.branch(), job.base(), ""));
        return new Result(handMade.titles(), false, repair);
    }

    private Compared compare(Job job, HandMade handMade) throws IOException {
        return steps.step("analyst", Compared.class, step -> {
            var store = new Store(job.root());
            new AnalystRun(store).compare(handMade.diff(), tools -> step.agent(AnalystRun.INSTRUCTIONS, tools));
            return new Compared(store.keepUsefulDraft());
        });
    }
}
