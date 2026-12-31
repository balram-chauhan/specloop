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

    public Path path() {
        return Path.of(folder);
    }

    Git git() {
        return new Git(path());
    }

    Requirements requirements() {
        return new Store(path()).approved();
    }
}
