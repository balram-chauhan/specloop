package specloop.change;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The few git commands we need. Hooks are switched off, because they would run code. */
public final class Git {

    /** Who wrote the commits of the agents. */
    public static final String AUTHOR = "specloop";

    private final Path folder;

    public Git(Path folder) {
        this.folder = folder;
    }

    /** Runs git and returns what it printed. */
    public String run(String... arguments) {
        var command = new ArrayList<>(List.of("git", "-c", "core.hooksPath=/dev/null",
                "-c", "commit.gpgsign=false", "-c", "core.quotePath=false"));
        command.addAll(List.of(arguments));
        try {
            Process process = new ProcessBuilder(command)
                    .directory(folder.toFile()).redirectErrorStream(true).start();
            process.getOutputStream().close();
            String output = new String(
                    process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            if (process.waitFor() != 0) {
                throw new IllegalArgumentException("git " + arguments[0] + " failed: " + output);
            }
            return output;
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not run git: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalArgumentException("git was interrupted.");
        }
    }

    /** For questions, and for clean-up that may have nothing to do. */
    public boolean succeeds(String... arguments) {
        try {
            run(arguments);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Commits under the tool's own name, so that history shows who wrote the code. */
    public void commit(String message) {
        run("-c", "user.name=" + AUTHOR, "-c", "user.email=specloop@localhost",
                "commit", "--quiet", "--message", message);
    }
}
