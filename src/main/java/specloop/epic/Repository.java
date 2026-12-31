package specloop.epic;

import java.nio.file.Path;
import specloop.change.Git;
import specloop.requirements.Requirements;
import specloop.requirements.Store;

/**
 * One of the repositories that an epic changes.
 *
 * @param name what the plan calls it: the name of its folder
 * @param folder the full path on this computer
 * @param test the command that runs its tests
 */
public record Repository(String name, String folder, String test) {

    static final String REMOTE = "origin";
    private static final String MAIN = "refs/remotes/" + REMOTE + "/HEAD";

    public Path path() {
        return Path.of(folder);
    }

    Git git() {
        return new Git(path());
    }

    boolean hasRemote() {
        return git().succeeds("remote", "get-url", REMOTE);
    }

    /** Gets what is new on GitHub. The files and branches that the person works with stay as they are. */
    void fetch() {
        git().run("fetch", "--quiet", "--prune", REMOTE);
        git().run("remote", "set-head", REMOTE, "--auto");
    }

    /** The name of the branch that pull requests are merged into, such as main. */
    String mainBranch() {
        return git().run("symbolic-ref", "--short", MAIN).substring(REMOTE.length() + 1);
    }

    /**
     * The commit that new work starts from: what is merged on GitHub, as far as we know. Whatever else the
     * person has checked out does not matter. Without GitHub, it is the last commit.
     */
    String newest() {
        return git().run("rev-parse", git().succeeds("rev-parse", "--verify", "--quiet", MAIN) ? MAIN : "HEAD");
    }

    Requirements requirements() {
        return new Store(path()).approvedAt(newest());
    }

    boolean isNew() {
        return Store.isNewProject(git().run("ls-tree", "-r", "--name-only", newest()).lines());
    }
}
