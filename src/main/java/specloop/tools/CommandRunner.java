package specloop.tools;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Runs a command in one folder, with a time limit and without your keys.
 *
 * <p>This is not a sandbox. The command has the same access to files and the internet as you do.
 */
public final class CommandRunner {

    private static final int MAX_OUTPUT = 12_000;
    private static final List<String> SECRET_WORDS =
            List.of("KEY", "TOKEN", "SECRET", "PASSWORD", "PASSWD", "CREDENTIAL");

    /** @param output the last part of what the command printed */
    public record Result(boolean passed, String output) {}

    /** Two test runs at once could want the same port or database, and fail for no good reason. */
    private static final Object ONE_AT_A_TIME = new Object();

    private final Path folder;
    private final Duration timeLimit;

    public CommandRunner(Path folder, Duration timeLimit) {
        this.folder = folder;
        this.timeLimit = timeLimit;
    }

    /** Waits if another command is running. That does not count for the time limit. */
    public Result run(String command) {
        synchronized (ONE_AT_A_TIME) {
            return runNow(command);
        }
    }

    private Result runNow(String command) {
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        var builder = windows
                ? new ProcessBuilder("cmd", "/c", command)
                : new ProcessBuilder("sh", "-c", command);
        builder.environment().keySet().removeIf(CommandRunner::looksSecret);
        try {
            // To a file, because a pipe that nobody empties would block the command.
            Path log = Files.createTempFile("specloop-", ".log");
            try {
                Process process = builder.directory(folder.toFile())
                        .redirectErrorStream(true)
                        .redirectInput(new File(windows ? "NUL" : "/dev/null"))
                        .redirectOutput(log.toFile())
                        .start();
                boolean finished = waitFor(process);
                String output = lastPart(log);
                return finished
                        ? new Result(process.exitValue() == 0, output)
                        : new Result(false, output + "\n[Stopped after " + timeLimit.toSeconds() + " seconds.]");
            } finally {
                Files.deleteIfExists(log);
            }
        } catch (IOException e) {
            throw new ToolException("The command could not be started: " + e.getMessage());
        }
    }

    private boolean waitFor(Process process) {
        try {
            if (process.waitFor(timeLimit.toMillis(), TimeUnit.MILLISECONDS)) {
                return true;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        // The shell's children would otherwise carry on by themselves.
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        return false;
    }

    static boolean looksSecret(String variable) {
        String upper = variable.toUpperCase(Locale.ROOT);
        return SECRET_WORDS.stream().anyMatch(upper::contains);
    }

    /** Test tools print their summary last, so the end is the part worth reading. */
    private static String lastPart(Path log) throws IOException {
        String all = new String(Files.readAllBytes(log), StandardCharsets.UTF_8).strip();
        return all.length() <= MAX_OUTPUT
                ? all
                : "[Earlier output left out.]\n" + all.substring(all.length() - MAX_OUTPUT);
    }
}
