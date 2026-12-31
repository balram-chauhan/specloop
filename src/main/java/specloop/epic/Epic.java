package specloop.epic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import specloop.change.Git;
import specloop.change.WorkingCopy;
import specloop.requirements.Requirements;
import specloop.requirements.Store;
import specloop.tools.Workspace;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Work that is too large for one pull request, and may need several repositories. It has a folder of its
 * own, because it belongs to none of them. That folder is a git repository, so every version is kept:
 *
 * <ul>
 *   <li>{@code repositories.json} says which repositories take part
 *   <li>{@code requirements.md} is what was approved for the whole epic, as in a project
 *   <li>{@code plan.md} is how that is split into pull requests
 *   <li>{@code progress.json} says which of them were started, and where they are
 * </ul>
 */
public final class Epic {

    static final String REPOSITORIES = "repositories.json";
    public static final String PLAN = "plan.md";

    private static final JsonMapper JSON =
            JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    private final Path root;
    private final List<Repository> repositories;

    private Epic(Path root, List<Repository> repositories) {
        this.root = root;
        this.repositories = List.copyOf(repositories);
    }

    public static boolean isIn(Path folder) {
        return Files.exists(folder.resolve(REPOSITORIES));
    }

    /** For commands that need a project with code. */
    public static void refuse(Path folder) {
        if (isIn(folder)) {
            throw new IllegalArgumentException("This folder holds an epic, not a project. See what to do next "
                    + "with: epic show <folder>");
        }
    }

    /** What a person says about a repository that takes part. */
    public record Choice(Path folder, String test) {}

    /** Finds out whether these repositories can take part. Changes nothing. */
    public static List<Repository> check(List<Choice> choices) {
        var names = new HashSet<String>();
        return choices.stream().map(choice -> {
            Path folder = new Store(choice.folder()).root();
            String name = folder.getFileName().toString();
            if (!names.add(name)) {
                throw new IllegalArgumentException("Two repositories are called " + name
                        + ". The plan could not tell them apart.");
            }
            var repository = new Repository(name, folder.toString(), choice.test());
            check(repository);
            return repository;
        }).toList();
    }

    private static void check(Repository repository) {
        String name = repository.name();
        if (!Files.isDirectory(repository.path())) {
            throw new IllegalArgumentException("The repository " + name + " is not at " + repository.folder()
                    + ". Correct the path in " + REPOSITORIES + ".");
        }
        if (!Workspace.mayBeRead(name) || name.contains(",")) {
            throw new IllegalArgumentException("A repository that takes part in an epic cannot be called "
                    + name + ". Clone it into a folder with another name.");
        }
        if (repository.test() == null || repository.test().isBlank()) {
            throw new IllegalArgumentException("The repository " + name + " needs a command that runs its tests.");
        }
        if (!repository.git().succeeds("rev-parse", "--verify", "--quiet", "HEAD")) {
            throw new IllegalArgumentException("The repository " + name + " has no commit yet. Make a first one, "
                    + "such as a README, so that there is a branch to merge into.");
        }
    }

    /**
     * @param folder must be new or empty
     * @param text what the person wants. It is kept in the first commit
     */
    public static Epic create(Path folder, List<Repository> repositories, String text) throws IOException {
        checkNew(folder, repositories);
        Files.createDirectories(folder);
        var git = new Git(folder);
        git.run("init", "--quiet");
        var epic = new Epic(folder.toRealPath(), repositories);
        epic.save(REPOSITORIES, JSON.writeValueAsString(repositories) + "\n", "Start the epic\n\n" + text.strip());
        return epic;
    }

    /** An epic never moves in with files that are there already. */
    public static void checkNew(Path folder, List<Repository> repositories) throws IOException {
        for (var repository : repositories) {
            if (folder.toAbsolutePath().normalize().startsWith(repository.path())) {
                throw new IllegalArgumentException("An epic belongs to no single repository, so its folder cannot be "
                        + "inside " + repository.name() + ". Put it next to it.");
            }
        }
        if (isIn(folder)) {
            throw new IllegalArgumentException("There is an epic in " + folder + " already. To change what it "
                    + "should do, use: requirements <folder> \"...\"");
        }
        if (Files.isDirectory(folder)) {
            try (var files = Files.list(folder)) {
                if (files.findAny().isPresent()) {
                    throw new IllegalArgumentException(folder + " is not empty. An epic needs a new folder.");
                }
            }
        } else if (Files.exists(folder)) {
            throw new IllegalArgumentException(folder + " is a file. An epic needs a new folder.");
        }
    }

    public static Epic open(Path folder) throws IOException {
        if (!isIn(folder)) {
            throw new IllegalArgumentException("There is no epic in " + folder + ". Start one with: epic new");
        }
        List<Repository> repositories;
        try {
            repositories = List.of(JSON.readValue(Files.readString(folder.resolve(REPOSITORIES)), Repository[].class));
        } catch (JacksonException e) {
            throw new IllegalArgumentException(REPOSITORIES + " could not be read: " + e.getOriginalMessage());
        }
        repositories.forEach(Epic::check);
        return new Epic(folder.toRealPath(), repositories);
    }

    public Path root() {
        return root;
    }

    public List<Repository> repositories() {
        return repositories;
    }

    /** Null if there is none with this name. */
    Repository repository(String name) {
        return repositories.stream().filter(r -> r.name().equals(name)).findFirst().orElse(null);
    }

    public Requirements approved() {
        return new Store(root).approved();
    }

    public boolean hasPlan() {
        return Files.exists(root.resolve(PLAN));
    }

    /** The plan as it is now, also if a person just edited it. */
    public EpicPlan plan() throws IOException {
        return hasPlan() ? EpicPlan.read(Files.readString(root.resolve(PLAN))) : EpicPlan.NONE;
    }

    /** Replaces the plan. What a person changed by hand before is a commit of its own, so it is not lost. */
    void save(EpicPlan plan, String reason) throws IOException {
        if (hasPlan()) {
            commit(PLAN, "Edit the plan by hand");
        }
        save(PLAN, plan.write(), reason);
    }

    /** Several parts can be worked on at the same time, so this and the next two take turns. */
    public synchronized Progress progress() throws IOException {
        return Progress.read(root);
    }

    synchronized void save(Progress.Entry entry, String what) throws IOException {
        save(Progress.FILE, progress().with(entry).write(), entry.part().id() + " " + what
                + (entry.url() == null ? "" : "\n\n" + entry.url()));
    }

    /** The part counts as not started, so its text in the plan can be changed again. */
    synchronized void forget(Progress.Entry entry, String what) throws IOException {
        save(Progress.FILE, progress().without(entry).write(), entry.part().id() + " " + what);
    }

    private void save(String file, String content, String message) throws IOException {
        Files.writeString(root.resolve(file), content);
        commit(file, message);
    }

    private void commit(String file, String message) {
        var git = new Git(root);
        if (git.run("status", "--porcelain", "--", file).isEmpty()) {
            return;
        }
        git.run("add", "--", file);
        git.commit(message);
    }

    /** Work that needs to read the code of all repositories. */
    @FunctionalInterface
    public interface Reading<T> {
        T run(Path folder) throws IOException;
    }

    /**
     * Puts all repositories next to each other in one folder, with the newest commit that new work would start
     * from. An agent that may only read there sees all of them, and nothing else.
     *
     * @param folder does not have to exist
     */
    public <T> T withCode(Path folder, Reading<T> work) throws IOException {
        for (var repository : repositories) {
            if (repository.hasRemote() && !repository.git().succeeds("fetch", "--quiet", Repository.REMOTE)) {
                System.err.println("Could not get the newest version of " + repository.name() + ", so this uses the "
                        + "one that is here.");
            }
        }
        return withCode(repositories, folder, work);
    }

    <T> T withCode(List<Repository> some, Path folder, Reading<T> work) throws IOException {
        Files.createDirectories(folder);
        try {
            for (var repository : some) {
                Delivery.removeLeftover(repository, folder.resolve(repository.name()));
                WorkingCopy.openThrowaway(repository.git(), folder.resolve(repository.name()), repository.newest());
            }
            return work.run(folder);
        } finally {
            for (var repository : some) {
                Delivery.removeLeftover(repository, folder.resolve(repository.name()));
            }
        }
    }

    /** For an agent that sees the folder of {@link #withCode}. */
    public String describe() {
        return "The product is made of several repositories. Each has a folder of its own in the current folder:\n"
                + repositories.stream().map(r -> "- " + r.name()
                                + (r.isNew() ? " (still empty)" : "")
                                + (r.requirements().all().isEmpty() ? ""
                                        : ". What it does today is in " + r.name() + "/" + Store.APPROVED))
                        .collect(Collectors.joining("\n"));
    }
}
