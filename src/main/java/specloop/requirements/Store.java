package specloop.requirements;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Stream;
import specloop.change.Git;

/**
 * Where requirements live in a project.
 *
 * <ul>
 *   <li>{@code requirements.md}, as last committed, is what was approved
 *   <li>{@code requirements-draft.md} is the version that is being worked on
 *   <li>every version of the draft is kept inside the {@code .git} folder
 * </ul>
 */
public final class Store {

    public static final String APPROVED = "requirements.md";
    public static final String DRAFT = "requirements-draft.md";

    private final Git git;
    private final Path root;
    private final Path versions;

    public Store(Path project) {
        if (!new Git(project).succeeds("rev-parse", "--show-toplevel")) {
            throw new IllegalArgumentException(project + " is not a git repository. Create the folder if "
                    + "needed, and run \"git init\" in it.");
        }
        this.root = Path.of(new Git(project).run("rev-parse", "--show-toplevel"));
        this.git = new Git(root);
        this.versions = root.resolve(git.run("rev-parse", "--git-dir")).resolve("specloop/drafts");
    }

    public Path root() {
        return root;
    }

    /** What the person last approved. */
    public Requirements approved() {
        return approvedAt("HEAD");
    }

    /** What was approved in a certain commit. */
    public Requirements approvedAt(String commit) {
        if (!git.succeeds("cat-file", "-e", commit + ":" + APPROVED)) {
            return Requirements.NONE;
        }
        var approved = Markdown.read(git.run("show", commit + ":" + APPROVED), APPROVED).requirements();
        var ids = new HashSet<String>();
        for (var r : approved.all()) {
            boolean complete = r.id() != null && ids.add(r.id()) && r.criteria().stream()
                    .allMatch(c -> c.id() != null && c.id().startsWith(r.id() + ".") && ids.add(c.id()));
            if (!complete) {
                throw new IllegalArgumentException(APPROVED + ": \"" + r.title() + "\" has an id that is missing, "
                        + "wrong or used twice. That file should only be changed by approving a draft.");
            }
        }
        return approved;
    }

    /** The current draft with all its ids, or the approved requirements if there is no draft. */
    public Draft draft() throws IOException {
        var approved = approved();
        if (!hasDraft()) {
            return new Draft(approved, List.of(), List.of());
        }
        var draft = Markdown.read(Files.readString(root.resolve(DRAFT)), DRAFT);
        return new Draft(Ids.settle(approved, draft.requirements().technology(),
                draft.requirements().all()), draft.assumptions(), draft.questions());
    }

    /** Whether there is nothing here yet that shows what the product is built with. */
    public boolean isNewProject() {
        return isNewProject(git.run("ls-files", "--cached", "--others", "--exclude-standard").lines());
    }

    /** @param files the paths of all its files */
    public static boolean isNewProject(Stream<String> files) {
        return files.allMatch(name ->
                name.equals(APPROVED) || name.equals(DRAFT) || name.matches("(?i)(readme|licen[sc]e|\\.git)[^/]*"));
    }

    public boolean hasDraft() {
        return Files.exists(root.resolve(DRAFT));
    }

    /** Replaces the draft. What was there before, also if a person wrote it, can be brought back. */
    public void save(Draft draft) throws IOException {
        keepVersion();
        Files.writeString(root.resolve(DRAFT), Markdown.write(draft));
        keepVersion();
    }

    /** Goes back one version. The one it leaves is set aside, not deleted. */
    public void undo() throws IOException {
        if (!hasDraft()) {
            throw new IllegalArgumentException("There is no draft.");
        }
        keepVersion();
        List<Path> all = versions();
        if (all.size() < 2) {
            throw new IllegalArgumentException("This is the first version of the draft.");
        }
        Files.writeString(root.resolve(DRAFT), Files.readString(all.get(all.size() - 2)));
        Path left = all.getLast();
        Files.move(left, left.resolveSibling(left.getFileName() + ".undone"));
    }

    /**
     * Keeps the draft only if it changes a requirement or asks something.
     *
     * @return whether there is a draft now
     */
    public boolean keepUsefulDraft() throws IOException {
        if (hasDraft() && draft().questions().isEmpty()
                && Changes.between(approved(), draft().requirements()).isEmpty()) {
            discard();
        }
        return hasDraft();
    }

    /** Puts the draft aside, with all its versions. */
    public void discard() throws IOException {
        if (!hasDraft()) {
            throw new IllegalArgumentException("There is no draft.");
        }
        close("discarded-");
    }

    /** The next draft starts its own history. */
    private void close(String reason) throws IOException {
        keepVersion();
        Files.delete(root.resolve(DRAFT));
        int number = 1;
        while (Files.exists(versions.resolveSibling("drafts-" + reason + number))) {
            number++;
        }
        Files.move(versions, versions.resolveSibling("drafts-" + reason + number));
    }

    /** Saves the draft as it is, unless it is the version that was saved last. */
    private void keepVersion() throws IOException {
        if (!hasDraft()) {
            return;
        }
        String now = Files.readString(root.resolve(DRAFT));
        List<Path> all = versions();
        if (!all.isEmpty() && Files.readString(all.getLast()).equals(now)) {
            return;
        }
        Files.createDirectories(versions);
        int number = 1;
        while (Files.exists(version(number)) || Files.exists(Path.of(version(number) + ".undone"))) {
            number++;
        }
        Files.writeString(version(number), now);
    }

    private Path version(int number) {
        return versions.resolve("%05d.md".formatted(number));
    }

    private List<Path> versions() throws IOException {
        if (!Files.isDirectory(versions)) {
            return List.of();
        }
        try (var files = Files.list(versions)) {
            return files.filter(file -> file.toString().endsWith(".md")).sorted().toList();
        }
    }

    /**
     * Makes the draft the approved version, and commits that one file in the person's own name.
     *
     * @throws IllegalArgumentException if the draft is not complete
     */
    public void approve() throws IOException {
        var draft = draft();
        check(draft);
        Files.writeString(root.resolve(APPROVED), Markdown.write(draft.requirements()));
        git.run("add", "--", APPROVED);
        var message = new StringBuilder("Approve requirements");
        if (!draft.assumptions().isEmpty()) {
            message.append("\n\nAssumptions:");
            draft.assumptions().forEach(a -> message.append("\n- ").append(a));
        }
        try {
            git.run("commit", "--quiet", "--message", message.toString(), "--only", "--", APPROVED);
        } catch (IllegalArgumentException e) {
            // Git may not know the person's name yet, for example. Leave nothing half approved.
            git.run("rm", "--quiet", "--cached", "--force", "--", APPROVED);
            Files.delete(root.resolve(APPROVED));
            if (git.succeeds("cat-file", "-e", "HEAD:" + APPROVED)) {
                git.run("checkout", "--quiet", "HEAD", "--", APPROVED);
            }
            throw e;
        }
        close("approved-");
    }

    /** Everything that has to be right before a person can approve. */
    public void check(Draft draft) {
        if (!hasDraft()) {
            throw new IllegalArgumentException("There is no draft to approve.");
        }
        checkApprovedFile();
        if (Changes.between(approved(), draft.requirements()).isEmpty()) {
            throw new IllegalArgumentException("The draft is the same as the approved requirements.");
        }
        for (var r : draft.requirements().all()) {
            if (r.title().isEmpty() || r.criteria().isEmpty()) {
                throw new IllegalArgumentException(r.id() + " needs a title and at least one point that can "
                        + "be checked. Add them, or ask for them in words.");
            }
        }
    }

    /** An edit there would be lost, so say so in time. */
    public void checkApprovedFile() {
        if (!git.run("status", "--porcelain", "--", APPROVED).isEmpty()) {
            throw new IllegalArgumentException(APPROVED + " has changes that are not committed. It holds what "
                    + "you approved, so make your changes in " + DRAFT + " and put " + APPROVED
                    + " back as it was.");
        }
    }
}
