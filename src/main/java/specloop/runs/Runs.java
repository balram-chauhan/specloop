package specloop.runs;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * All runs on this computer, each in a folder of its own under {@code ~/.specloop/runs}. They are not
 * in the project, because a log holds everything the agent read and should not be committed.
 */
@Component
public class Runs {

    public enum State {
        RUNNING,
        FINISHED,
        /** It ended early for a reason it could report. */
        STOPPED,
        /** The program ended without a word, as after Ctrl+C or a crash. */
        INTERRUPTED
    }

    /** @param steps the events of each step, if several agents took part */
    public record Run(String id, State state, List<Event> events, Map<String, List<Event>> steps) {

        public Start start() {
            return ((Event.Started) events.getFirst()).start();
        }

        public boolean canContinue() {
            return start().command() != Start.Command.EVAL && start().command() != Start.Command.PART
                    && (state == State.STOPPED || state == State.INTERRUPTED);
        }

        /** Whether an agent has changed any file. */
        public boolean hasWritten() {
            return everything().anyMatch(Event.Wrote.class::isInstance);
        }

        /** The model's replies so far, by all agents. */
        public long replies() {
            return everything().filter(e -> e instanceof Event.Said s && s.role() == MessageType.ASSISTANT).count();
        }

        private Stream<Event> everything() {
            return Stream.concat(events.stream(), steps.values().stream().flatMap(List::stream));
        }

        public double dollars() {
            return everything().mapToDouble(e -> e instanceof Event.Called c ? c.dollars() : 0).sum();
        }
    }

    private final Path home;

    public Runs(Environment settings) {
        this.home = Path.of(settings.getProperty("specloop.home",
                Path.of(System.getProperty("user.home"), ".specloop").toString()), "runs");
    }

    /** A new id, which is also the name of the run's folder. */
    public String newId() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
    }

    public RunLog create(String id, Start start) throws IOException {
        createPrivate(home);
        Path folder = home.resolve(id);
        if (Files.exists(folder)) {
            throw new FileAlreadyExistsException(folder.toString());
        }
        createPrivate(folder);
        return RunLog.create(folder, start);
    }

    public RunLog reopen(String id) throws IOException {
        return RunLog.reopen(find(id));
    }

    public Run get(String id) throws IOException {
        Path folder = find(id);
        // In this order, or a run that ends in between would look interrupted.
        boolean open = RunLog.isOpen(folder);
        List<Event> events = RunLog.read(folder);
        if (events.isEmpty()) {
            throw new IOException("the log of run " + id + " is empty");
        }
        State state = open ? State.RUNNING
                : !(events.getLast() instanceof Event.Ended ended) ? State.INTERRUPTED
                : ended.finished() ? State.FINISHED : State.STOPPED;
        return new Run(id, state, events, Steps.read(folder));
    }

    /** Newest first. Runs that cannot be read are left out. */
    public List<Run> all() throws IOException {
        var runs = new ArrayList<Run>();
        if (Files.isDirectory(home)) {
            List<String> ids;
            try (var folders = Files.list(home)) {
                ids = folders.map(folder -> folder.getFileName().toString()).sorted().toList().reversed();
            }
            for (String id : ids) {
                try {
                    runs.add(get(id));
                } catch (IOException | IllegalArgumentException e) {
                    // Not one of ours, or damaged.
                }
            }
        }
        return runs;
    }

    /** Where a run keeps its files. */
    public Path find(String id) {
        // Only a plain name, never a path to somewhere else.
        if (!id.matches("[0-9-]+") || !Files.isDirectory(home.resolve(id))) {
            throw new IllegalArgumentException("There is no run " + id + ". See them all with: specloop runs");
        }
        return home.resolve(id);
    }

    /** Only the owner may look inside, where the system supports that. */
    private static void createPrivate(Path folder) throws IOException {
        if (Files.isDirectory(folder)) {
            return;
        }
        if (folder.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createDirectories(folder,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        } else {
            Files.createDirectories(folder);
        }
    }
}
