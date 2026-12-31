package specloop.change;

import java.nio.file.Files;
import java.nio.file.Path;

/** A second working folder that shares the project's history. Git calls it a worktree. */
public final class WorkingCopy {

    private WorkingCopy() {}

    /** Opens the copy on a branch. If the branch is new, it starts at the given commit. */
    public static void open(Git project, Path folder, String branch, String start) {
        if (Files.isDirectory(folder)) {
            return; // The program was interrupted, and everything is still there.
        }
        forget(project, folder);
        if (exists(project, branch)) {
            project.run("worktree", "add", "--quiet", folder.toString(), branch);
        } else {
            project.run("worktree", "add", "--quiet", "--no-track", "-b", branch, folder.toString(), start);
        }
    }

    /** Opens the copy at a commit, without a branch. What is written there leads nowhere. */
    public static void openThrowaway(Git project, Path folder, String commit) {
        if (!Files.isDirectory(folder)) {
            forget(project, folder);
            project.run("worktree", "add", "--quiet", "--detach", folder.toString(), commit);
        }
    }

    public static void remove(Git project, Path folder) {
        project.run("worktree", "remove", "--force", folder.toString());
    }

    public static boolean exists(Git project, String branch) {
        return project.succeeds("rev-parse", "--verify", "--quiet", "refs/heads/" + branch);
    }

    /** If the copy was deleted by hand, git still remembers it. Usually this has nothing to do. */
    private static void forget(Git project, Path folder) {
        project.succeeds("worktree", "remove", "--force", folder.toString());
    }
}
