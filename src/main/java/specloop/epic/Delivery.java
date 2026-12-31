package specloop.epic;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
import specloop.requirements.Requirement;
import specloop.requirements.Requirements;
import specloop.requirements.Store;

/**
 * Turns the plan of an epic into merged pull requests. Parts that do not need each other are built at the same
 * time. As in {@link Build}, plain code decides what comes next. It can open a pull request, but it has no way to merge one: that is what the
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
         * Works until the build is done. Several can work at the same time, each in its own thread. If it was interrupted before, it goes on from there.
         *
         * @param then gets the result, before the run counts as finished
         * @throws AgentStoppedException if an agent stopped early
         */
        void work(String run, Part part, Build.Context context, Then then) throws IOException;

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
    private final int parallel;
    private final Path scratch;
    private final Map<String, Object> locks = new ConcurrentHashMap<>();
    private final Map<String, Heard> heard = new HashMap<>();
    private final Consumer<String> say;

    /**
     * @param parallel how many builds may work at the same time
     * @param say told in a few words about everything that a person wants to know, from any thread
     */
    public Delivery(Epic epic, Builds builds, GitHub gitHub, int parallel, Consumer<String> say) {
        this.epic = epic;
        this.builds = builds;
        this.gitHub = gitHub;
        this.parallel = parallel;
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
     * @param every how long to wait between two looks at the open pull requests, or null to end as soon as there
     *     is nothing left to do without a person
     */
    public Outcome run(Duration every) throws IOException {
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
            return work(every);
        }
    }

    /**
     * One thread, this one, decides everything. The others only build, each one part. They tell this one when
     * they are done by putting the id of the part in a queue.
     */
    private Outcome work(Duration every) throws IOException {
        var active = new HashSet<String>();
        var done = new LinkedBlockingQueue<String>();
        var failures = new LinkedBlockingQueue<Exception>();
        List<String> shown = List.of();
        try (var workers = Executors.newFixedThreadPool(parallel)) { // At the end, waits for all of them.
            while (true) {
                if (failures.isEmpty()) {
                    try {
                        for (Entry entry : next(active, every)) {
                            active.add(entry.part().id());
                            workers.execute(() -> {
                                try {
                                    build(entry);
                                } catch (Exception e) {
                                    failures.add(e);
                                } catch (Error e) {
                                    failures.add(new IllegalStateException(e));
                                } finally {
                                    done.add(entry.part().id());
                                }
                            });
                        }
                    } catch (IOException | RuntimeException e) {
                        failures.add(e);
                    }
                }
                if (active.isEmpty()) {
                    if (!failures.isEmpty()) {
                        throw failures.poll();
                    }
                    var waiting = epic.progress().all().stream().filter(e -> e.state() == State.OPEN).toList();
                    if (waiting.isEmpty()) {
                        return Outcome.DONE;
                    }
                    if (every == null) {
                        return Outcome.WAITING;
                    }
                    var urls = waiting.stream().map(Entry::url).toList();
                    if (!urls.equals(shown)) {
                        say.accept("Waiting for you to merge or comment:\n   " + String.join("\n   ", urls));
                        shown = urls;
                    }
                } else if (!failures.isEmpty()) {
                    say.accept("Something went wrong, so nothing new begins. Waiting for: "
                            + String.join(", ", active.stream().sorted().toList()));
                }
                String finished = every == null || !failures.isEmpty() ? done.take()
                        : done.poll(every.toMillis(), TimeUnit.MILLISECONDS);
                if (finished != null) {
                    active.remove(finished);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The work was interrupted.");
        } catch (IOException | RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Everything that can be built now, apart from what is being built already. */
    private List<Entry> next(Set<String> active, Duration every) throws IOException {
        var ready = new ArrayList<Entry>();
        for (Entry entry : epic.progress().all()) {
            if (active.contains(entry.part().id()) || entry.state() == State.MERGED) {
                continue;
            }
            var now = entry.run() != null ? entry : follow(entry, every);
            if (now != null) {
                ready.add(now);
            }
        }
        var progress = epic.progress();
        var plan = epic.plan().parts();
        if (plan.stream().allMatch(p -> progress.of(p.id()) != null)) {
            return ready;
        }
        checkPlan(epic); // The person may have edited it in the meantime.
        for (Part part : plan) {
            // Not earlier than there is a free worker, because it should start from the newest version.
            if (active.size() + ready.size() < parallel && progress.of(part.id()) == null
                    && part.after().stream().allMatch(progress::isMerged)) {
                ready.add(begin(part));
            }
        }
        return ready;
    }

    /** Work on the same repository that must not happen at the same time. */
    private <T> T alone(Repository repository, Callable<T> work) throws IOException {
        synchronized (locks.computeIfAbsent(repository.name(), name -> new Object())) {
            try {
                return work.call();
            } catch (IOException | RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private void fetch(Repository repository) throws IOException {
        alone(repository, () -> {
            repository.fetch();
            return null;
        });
    }

    /** Starts from what is merged by now, so that each part builds on those it needs. */
    private Entry begin(Part part) throws IOException {
        var repository = epic.repository(part.repository());
        fetch(repository);
        var git = repository.git();
        String wanted = "specloop/" + epic.root().getFileName().toString().replaceAll("[^A-Za-z0-9]+", "-") + "-"
                + part.id().toLowerCase();
        String branch = wanted;
        for (int i = 2; git.succeeds("rev-parse", "--verify", "--quiet", remote(branch)); i++) {
            branch = wanted + "-" + i;
        }
        say.accept(part.id() + ": " + part.title() + " (in " + repository.name() + ")");
        // Parts that are built at the same time do not see each other's requirements, so nobody else may get this id.
        String id = repository.requirements().freeId(epic.progress().all().stream()
                .filter(e -> e.part().repository().equals(repository.name())).map(Entry::requirement).toList());
        var job = new Build.Job(repository.path(), approvePoints(part, id, repository), null, null, "");
        String run = builds.create(job, repository, part.id() + ": " + part.title());
        var entry = new Entry(part, id, State.BUILDING, branch, run, 0, null, List.of(), List.of());
        epic.save(entry, "is being built");
        return entry;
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
    private String approvePoints(Part part, String id, Repository repository) throws IOException {
        var before = repository.requirements();
        var technology = before.technology().isEmpty() && repository.isNew() ? epic.approved().technology()
                : before.technology();
        var points = part.points().stream().distinct().toList();
        var after = before.with(technology, new Requirement(id, part.title(), "", IntStream.range(0, points.size())
                .mapToObj(i -> new Criterion(id + "." + (i + 1), points.get(i))).toList()), part.replaces());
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
        return alone(repository, () -> {
            Path copy = scratch.resolve(repository.name());
            Files.createDirectories(scratch);
            removeLeftover(repository, copy);
            WorkingCopy.openThrowaway(repository.git(), copy, commit);
            try {
                return work.run(copy);
            } finally {
                WorkingCopy.remove(repository.git(), copy);
            }
        });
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
            for (var other : others) {
                fetch(other); // A part that this one needs may have been merged there.
            }
            epic.withCode(others, scratch.resolve(entry.part().id()), code -> {
                List<?> tools = others.isEmpty() ? List.of() : List.of(new OtherRepositories(code));
                builds.work(entry.run(), entry.part(), new Build.Context(background(entry), tools, true),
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
    private String background(Entry entry) throws IOException {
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
                share. If their code differs from the plan, follow the code and say so.%s""".formatted(part.title(),
                part.details(), points.map(p -> "- " + p).collect(Collectors.joining("\n")), meanwhile(part));
    }

    /** So that two developers do not build the same thing. */
    private String meanwhile(Part part) throws IOException {
        var others = epic.progress().all().stream().filter(e -> e.state() != State.MERGED).map(Entry::part)
                .filter(p -> !p.id().equals(part.id()))
                .map(p -> "- In " + p.repository() + ": " + p.title() + ". " + String.join(" ", p.points())).toList();
        return others.isEmpty() ? "" : "\n\nOthers are building this at the same time, and it is not merged yet. Leave "
                + "it to them:\n" + String.join("\n", others);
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
            say.accept((ready ? "Up to date again, please look: " : "Changed, but NOT ready: ") + pull.url());
        }
        epic.save(entry.open(pull), ready ? "waits for review" : "needs help");
        git.run("branch", "--quiet", "-D", job.branch());
    }

    /** The person may have pushed to the same branch. Their commits are never overwritten. */
    private void push(Entry entry, Repository repository, String work) throws IOException {
        alone(repository, () -> {
            pushAlone(entry, repository, work);
            return null;
        });
    }

    private void pushAlone(Entry entry, Repository repository, String work) throws IOException {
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
                + "not for the agent. You can also push commits to this branch. Parts that need this one start after the merge.";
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

    /** The comments on a pull request, and since when there are no newer ones. */
    private record Heard(List<Comment> comments, long since) {}

    /** @return what has to be built now because of what happened to the pull request, or null */
    private Entry follow(Entry entry, Duration every) throws IOException {
        var repository = epic.repository(entry.part().repository());
        String id = entry.part().id();
        Pull pull;
        List<Comment> open;
        try {
            pull = gitHub.look(repository, entry.pull());
            open = pull.closed() ? List.of() : gitHub.comments(repository, entry.pull()).stream()
                    .filter(c -> !entry.seen().contains(c.id()))
                    .filter(c -> !c.text().toLowerCase().startsWith(FOR_PEOPLE)).toList();
        } catch (GitHub.Problem e) {
            say.accept("Could not look at " + entry.url() + ". " + e.getMessage()); // Perhaps next time.
            return null;
        }
        if (pull.merged()) {
            epic.save(entry.merged(), "is merged");
            say.accept(id + " is merged.");
            return null;
        }
        if (pull.closed()) {
            epic.forget(entry, "was closed without a merge");
            throw new IllegalArgumentException(id + " was closed without a merge, so the epic stops here. Change the "
                    + "plan if you want something else. The next epic run builds this part again.");
        }
        if (!open.isEmpty()) {
            // A person often writes several comments in a row, so wait until no new one arrives.
            var before = heard.get(id);
            if (before == null || !before.comments().equals(open)) {
                before = new Heard(open, System.nanoTime());
                heard.put(id, before);
            }
            if (every != null && System.nanoTime() - before.since() < every.toNanos()) {
                return null;
            }
            say.accept("Working on your comments: " + entry.url());
            return change(entry, repository, open);
        }
        if (pull.conflict()) {
            fetch(repository);
            if (!repository.git().succeeds("merge-base", "--is-ancestor", repository.newest(), remote(entry.branch()))) {
                say.accept("Something else was merged, so this is brought up to date: " + entry.url());
                return change(entry, repository, List.of());
            }
        }
        return null;
    }

    /** Goes on from the branch on GitHub, which may hold commits of the person. */
    private Entry change(Entry entry, Repository repository, List<Comment> comments) throws IOException {
        fetch(repository);
        String main = repository.newest();
        var updated = update(entry, repository, main);
        var wishes = new ArrayList<>(comments.stream()
                .map(c -> (c.about().isEmpty() ? "" : "[" + c.about() + "] ") + c.text()).toList());
        if (!updated.conflicts().isEmpty()) {
            wishes.add("Other work was merged into the main branch, and both changed the same places. Solve the "
                    + "conflicts in these files so that both changes work, and remove the markers: "
                    + String.join(", ", updated.conflicts()));
        }
        var job = new Build.Job(repository.path(), main, null, updated.commit(), String.join("\n\n", wishes));
        String run = builds.create(job, repository, entry.part().id() + ": " + entry.part().title());
        var building = entry.building(run, comments.stream().map(Comment::id).toList());
        epic.save(building, "is being changed");
        return building;
    }

    private record Updated(String commit, List<String> conflicts) {}

    /**
     * Merges the main branch into the branch of a part. Two parts always meet in the file with the requirements,
     * where both add theirs at the end. A program can solve that. Other conflicts are left in the files for the
     * developer.
     */
    private Updated update(Entry entry, Repository repository, String main) throws IOException {
        return inCopy(repository, remote(entry.branch()), copy -> {
            var git = new Git(copy);
            String[] as = {"-c", "user.name=" + Git.AUTHOR, "-c", "user.email=specloop@localhost"};
            List<String> conflicts = List.of();
            try {
                git.run(as[0], as[1], as[2], as[3], "merge", "--quiet", "--no-edit", main);
            } catch (IllegalArgumentException e) {
                conflicts = git.run("diff", "--name-only", "--diff-filter=U").lines().toList();
                if (conflicts.isEmpty()) {
                    throw e;
                }
                if (conflicts.contains(Store.APPROVED)) {
                    Files.writeString(copy.resolve(Store.APPROVED), Markdown.write(together(entry, repository, main)));
                    conflicts = conflicts.stream().filter(file -> !file.equals(Store.APPROVED)).toList();
                }
                git.run("add", "--all");
                git.commit("Merge the main branch"
                        + (conflicts.isEmpty() ? "" : "\n\nNot solved yet: " + String.join(", ", conflicts)));
            }
            return new Updated(git.run("rev-parse", "HEAD"), conflicts);
        });
    }

    /** What is approved on the main branch by now, and the points of this part as they are on its branch. */
    private Requirements together(Entry entry, Repository repository, String main) {
        var store = new Store(repository.path());
        var there = store.approvedAt(main);
        var here = store.approvedAt(remote(entry.branch()));
        var ours = here.find(entry.requirement());
        if (ours == null) {
            throw new IllegalArgumentException(entry.requirement() + " is missing in " + Store.APPROVED + " on "
                    + entry.branch() + ". Merge the main branch into it by hand.");
        }
        return there.with(there.technology().isEmpty() ? here.technology() : there.technology(), ours,
                entry.part().replaces());
    }
}
