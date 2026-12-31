package specloop.epic;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import specloop.change.Git;
import specloop.change.WorkingCopy;
import specloop.delivery.Build;
import specloop.delivery.Build.Status;
import specloop.epic.GitHub.Comment;
import specloop.epic.GitHub.Pull;
import specloop.epic.Progress.Entry;
import specloop.epic.Progress.State;
import specloop.harness.AgentStoppedException;
import specloop.requirements.Criterion;
import specloop.requirements.Markdown;
import specloop.requirements.Store;

/**
 * Turns the plan of an epic into merged pull requests, one after the other. As in {@link Build}, plain code
 * decides what comes next. It can open a pull request, but it has no way to merge one: that is what the
 * person is for.
 */
public final class Delivery {

    /** Comments that start like this are for people, not for the agent. */
    static final String FOR_PEOPLE = "note:";

    /** Runs the builds, each as a run of its own that can be continued. */
    public interface Builds {

        /**
         * Makes a new run, but does not start to work.
         *
         * @param title for the list of runs
         * @return its id
         */
        String create(Build.Job job, Repository repository, String title) throws IOException;

        /**
         * Works until the build is done. If it was interrupted before, it goes on from there.
         *
         * @param then gets the result, before the run counts as finished
         * @throws AgentStoppedException if an agent stopped early
         */
        void work(String run, Build.Context context, Then then) throws IOException;

        /** Whether an agent has written anything in this run. */
        boolean hasWritten(String run) throws IOException;
    }

    @FunctionalInterface
    public interface Then {
        void accept(Build.Job job, Build.Result result) throws IOException;
    }

    public enum Outcome {
        /** Every part is merged. */
        DONE,
        /** A pull request is open, and the program was told not to wait. */
        WAITING
    }

    private final Epic epic;
    private final Builds builds;
    private final GitHub gitHub;
    private final Path scratch;
    private final Consumer<String> say;

    /** @param say told in a few words about everything that a person wants to know */
    public Delivery(Epic epic, Builds builds, GitHub gitHub, Consumer<String> say) {
        this.epic = epic;
        this.builds = builds;
        this.gitHub = gitHub;
        // Always the same place, so that copies that a crash left behind are found and removed.
        this.scratch = epic.root().resolve(".git/specloop-copies");
        this.say = say;
    }

    /** Finds out before any money is spent whether the work can be delivered at all. */
    public static void check(Epic epic, GitHub gitHub) throws IOException {
        checkPlan(epic);
        for (var repository : epic.repositories()) {
            if (!repository.hasRemote()) {
                throw new IllegalArgumentException("The repository " + repository.name() + " is not on GitHub yet. "
                        + "It needs a remote called " + Repository.REMOTE + ".");
            }
            gitHub.checkAccess(repository);
            repository.fetch();
        }
    }

    private static void checkPlan(Epic epic) throws IOException {
        var problems = epic.plan().problems(epic);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("The plan does not fit, so the epic stops here:\n- "
                    + String.join("\n- ", problems) + "\nCorrect it with: epic plan <folder>");
        }
    }

    /**
     * Works until the epic is done.
     *
     * @param waiting called while a pull request waits for a person, before each new look. It says how long
     *     by when it returns. False means to stop instead
     */
    public Outcome run(Predicate<Entry> waiting) throws IOException {
        try (var file = FileChannel.open(epic.root().resolve(".git/specloop.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE)) {
            boolean free;
            try {
                free = file.tryLock() != null;
            } catch (OverlappingFileLockException e) {
                free = false;
            }
            if (!free) {
                throw new IllegalArgumentException("This epic is being worked on already, in another window perhaps.");
            }
            return work(waiting);
        }
    }

    private Outcome work(Predicate<Entry> waiting) throws IOException {
        while (true) {
            var entry = epic.progress().current();
            if (entry == null) {
                checkPlan(epic); // The person may have edited it in the meantime.
                var progress = epic.progress();
                var next = epic.plan().parts().stream().filter(p -> progress.of(p.id()) == null).findFirst();
                if (next.isEmpty()) {
                    return Outcome.DONE;
                }
                begin(next.get());
            } else if (entry.run() != null) {
                build(entry);
            } else if (!follow(entry, waiting)) {
                return Outcome.WAITING;
            }
        }
    }

    /** Starts from what is merged by now, so that each part builds on those before it. */
    private void begin(Part part) throws IOException {
        var repository = epic.repository(part.repository());
        repository.fetch();
        var git = repository.git();
        String wanted = "specloop/" + epic.root().getFileName().toString().replaceAll("[^A-Za-z0-9]+", "-") + "-"
                + part.id().toLowerCase();
        String branch = wanted;
        for (int i = 2; git.succeeds("rev-parse", "--verify", "--quiet", remote(branch)); i++) {
            branch = wanted + "-" + i;
        }
        say.accept(part.id() + ": " + part.title() + " (in " + repository.name() + ")");
        var job = new Build.Job(repository.path(), approvePoints(part, repository), null, null, "");
        String run = builds.create(job, repository, part.id() + ": " + part.title());
        epic.save(new Entry(part, State.BUILDING, branch, run, 0, null, List.of(), List.of()), "is being built");
    }

    private static String remote(String branch) {
        return "refs/remotes/" + Repository.REMOTE + "/" + branch;
    }

    /**
     * Adds the points of the part to the requirements of its repository, so that everything that works for a
     * single project works here too. It becomes final when the person merges.
     *
     * @return the new commit. No branch points to it yet
     */
    private String approvePoints(Part part, Repository repository) throws IOException {
        var before = repository.requirements();
        var technology = before.technology().isEmpty() && repository.isNew() ? epic.approved().technology()
                : before.technology();
        var after = before.with(technology, part.title(), part.points(), part.replaces());
        return inCopy(repository, repository.newest(), copy -> {
            Files.writeString(copy.resolve(Store.APPROVED), Markdown.write(after));
            var git = new Git(copy);
            git.run("add", "--force", "--", Store.APPROVED);
            git.commit("Add the requirements of: " + part.title() + "\n\n" + part.id() + " of the epic "
                    + epic.root().getFileName() + ".");
            return git.run("rev-parse", "HEAD");
        });
    }

    private <T> T inCopy(Repository repository, String commit, Epic.Reading<T> work) throws IOException {
        Path copy = scratch.resolve(repository.name());
        Files.createDirectories(scratch);
        removeLeftover(repository, copy);
        WorkingCopy.openThrowaway(repository.git(), copy, commit);
        try {
            return work.run(copy);
        } finally {
            WorkingCopy.remove(repository.git(), copy);
        }
    }

    static void removeLeftover(Repository repository, Path copy) {
        if (Files.isDirectory(copy)) {
            WorkingCopy.remove(repository.git(), copy);
        }
    }

    private void build(Entry entry) throws IOException {
        var repository = epic.repository(entry.part().repository());
        try {
            var others = epic.repositories().stream().filter(r -> !r.equals(repository)).toList();
            others.forEach(Repository::fetch); // A part before this one may have been merged there.
            epic.withCode(others, scratch.resolve("others"), code -> {
                List<?> tools = others.isEmpty() ? List.of() : List.of(new OtherRepositories(code));
                builds.work(entry.run(), new Build.Context(background(entry), tools),
                        (job, result) -> deliver(entry, repository, job, result));
                return null;
            });
        } catch (IllegalArgumentException e) {
            if (!builds.hasWritten(entry.run())) {
                // It could not even start, because the tests of the project fail for example. Going on with
                // the same run would end the same way, so the next attempt begins again.
                if (entry.state() == State.BUILDING) {
                    epic.forget(entry, "could not start");
                } else {
                    epic.save(entry.withoutRun(), "could not go on");
                }
            }
            throw e;
        }
    }

    /** What an agent should know that is not in the repository it works in. */
    private String background(Entry entry) {
        var part = entry.part();
        var points = epic.approved().all().stream().flatMap(r -> r.criteria().stream())
                .filter(c -> part.fulfils().contains(c.id())).map(Criterion::text);
        return """
                This is one part of a larger piece of work: %s. Do only this part. Notes from the plan:
                %s

                Together with other parts, it will lead to this. Those points are for orientation. Do not name \
                them in tests:
                %s

                If you have tools for other repositories, look there before you use or offer something that they \
                share. If their code differs from the plan, follow the code and say so.""".formatted(part.title(),
                part.details(), points.map(p -> "- " + p).collect(Collectors.joining("\n")));
    }

    private void deliver(Entry entry, Repository repository, Build.Job job, Build.Result result) throws IOException {
        var git = repository.git();
        if (!WorkingCopy.exists(git, job.branch())) {
            // Nothing was written, not even something half done.
            epic.forget(entry, "came to nothing");
            throw new IllegalArgumentException("The developer changed nothing for " + entry.part().id() + ": "
                    + result.report() + "\nMake the plan clearer, or use another model. The next epic run tries again.");
        }
        boolean ready = result.status() == Status.READY;
        Pull pull = entry.state() == State.BUILDING ? null : gitHub.look(repository, entry.pull());
        if (pull != null && pull.closed()) {
            say.accept("You decided on " + pull.url() + " in the meantime, so this last change is left out.");
            epic.save(entry.open(pull), "was decided on");
            git.run("branch", "--quiet", "-D", job.branch());
            return;
        }
        push(entry, repository, job.branch());
        if (entry.state() == State.BUILDING) {
            pull = gitHub.find(repository, entry.branch());
            if (pull == null) { // Or else we were interrupted right after it was opened.
                pull = gitHub.open(repository, entry.branch(), entry.part().title(), text(entry.part(), result), !ready);
            }
            say.accept((ready ? "Ready for your review: " : "NOT ready, please help: ") + pull.url());
        } else {
            gitHub.reply(repository, entry.pull(), summary(result));
            say.accept((ready ? "Changed as you asked: " : "Changed, but NOT ready: ") + pull.url());
        }
        epic.save(entry.open(pull), ready ? "waits for review" : "needs help");
        git.run("branch", "--quiet", "-D", job.branch());
    }

    /** The person may have pushed to the same branch. Their commits are never overwritten. */
    private void push(Entry entry, Repository repository, String work) throws IOException {
        repository.fetch();
        var git = repository.git();
        String there = remote(entry.branch());
        if (git.succeeds("rev-parse", "--verify", "--quiet", there)
                && !git.succeeds("merge-base", "--is-ancestor", there, work)) {
            String both = inCopy(repository, work, copy -> {
                try {
                    new Git(copy).run("-c", "user.name=" + Git.AUTHOR, "-c", "user.email=specloop@localhost",
                            "merge", "--quiet", "--no-edit", there);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("You and the agent changed the same lines in "
                            + repository.name() + ". Merge its branch " + work + " into " + entry.branch()
                            + " by hand and push that. Then use epic run again.");
                }
                return new Git(copy).run("rev-parse", "HEAD");
            });
            git.run("update-ref", "refs/heads/" + work, both);
        }
        git.run("push", "--quiet", Repository.REMOTE, "refs/heads/" + work + ":refs/heads/" + entry.branch());
    }

    private String text(Part part, Build.Result result) {
        return "What is true after this:\n\n" + bullets(part.points()) + "\n\n" + summary(result)
                + "\n\n---\n" + part.id() + " of the epic " + epic.root().getFileName() + ", written by specloop. To "
                + "have something changed, comment here or on a line. Start with \"" + FOR_PEOPLE + "\" if a comment is "
                + "not for the agent. You can also push commits to this branch. The next part starts after the merge.";
    }

    private static String summary(Build.Result result) {
        var text = new StringBuilder();
        if (result.status() != Status.READY) {
            text.append("**Not ready.** The agents could not solve this:\n\n").append(bullets(result.problems()))
                    .append("\n\n");
        }
        text.append(result.report().isBlank() ? "Nothing had to be changed." : result.report().strip());
        if (!result.notes().isEmpty()) {
            text.append("\n\nThe reviewers were not certain about this, or found it minor. Please look yourself:\n\n")
                    .append(bullets(result.notes().stream().map(Object::toString).toList()));
        }
        return text.toString();
    }

    private static String bullets(List<String> points) {
        return points.stream().map(p -> "- " + p.replace("\n", "\n  ")).collect(Collectors.joining("\n"));
    }

    /** @return false if a person has to act, and the program should not wait for that */
    private boolean follow(Entry entry, Predicate<Entry> waiting) throws IOException {
        var repository = epic.repository(entry.part().repository());
        List<Comment> before = null;
        while (true) {
            List<Comment> open = null;
            try {
                var pull = gitHub.look(repository, entry.pull());
                if (pull.merged()) {
                    epic.save(entry.merged(), "is merged");
                    say.accept(entry.part().id() + " is merged.");
                    return true;
                }
                if (pull.closed()) {
                    epic.forget(entry, "was closed without a merge");
                    throw new IllegalArgumentException(entry.part().id() + " was closed without a merge, so the epic "
                            + "stops here. Change the plan if you want something else. The next epic run builds this "
                            + "part again.");
                }
                open = gitHub.comments(repository, entry.pull()).stream()
                        .filter(c -> !entry.seen().contains(c.id()))
                        .filter(c -> !c.text().toLowerCase().startsWith(FOR_PEOPLE)).toList();
            } catch (GitHub.Problem e) {
                say.accept("Could not look at " + entry.url() + ". " + e.getMessage()); // Perhaps next time.
            }
            // A person often writes several comments in a row, so wait until no new one arrives.
            boolean settled = open != null && !open.isEmpty() && open.equals(before);
            if (settled || (!waiting.test(entry) && !settled)) {
                if (open == null || open.isEmpty()) {
                    return false;
                }
                change(entry, repository, open);
                return true;
            }
            before = open;
        }
    }

    /** Goes on from the branch on GitHub, which may hold commits of the person. */
    private void change(Entry entry, Repository repository, List<Comment> comments) throws IOException {
        say.accept("Working on your comments: " + entry.url());
        repository.fetch();
        String wishes = comments.stream().map(c -> (c.about().isEmpty() ? "" : "[" + c.about() + "] ") + c.text())
                .collect(Collectors.joining("\n\n"));
        var job = new Build.Job(repository.path(), repository.newest(), null, Repository.REMOTE + "/" + entry.branch(),
                wishes);
        String run = builds.create(job, repository, entry.part().id() + ": " + entry.part().title());
        epic.save(entry.building(run, comments.stream().map(Comment::id).toList()), "is being changed");
    }
}
