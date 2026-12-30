package specloop.runs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.springframework.ai.chat.messages.Message;
import specloop.harness.AgentListener;
import specloop.harness.Transcript;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The transcript of a run, saved as it happens: one line of JSON for each event, in {@code
 * log.jsonl}. Lines are only added, never changed, so a crash can damage no more than the last one.
 *
 * <p>While it is open, nobody else can continue the same run.
 */
public final class RunLog extends Transcript implements AgentListener, AutoCloseable {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String LOG = "log.jsonl";
    private static final String LOCK = "lock";

    private final Path folder;
    private final FileChannel lockFile;
    private final Start start;
    private final List<String> written = new ArrayList<>();
    private double spentThisTime;

    private RunLog(Path folder, FileChannel lockFile, Start start) {
        this.folder = folder;
        this.lockFile = lockFile;
        this.start = start;
    }

    /** Begins a new run in an empty folder. */
    static RunLog create(Path folder, Start start) throws IOException {
        var log = new RunLog(folder, lock(folder), start);
        log.append(new Event.Started(now(), start));
        return log;
    }

    /** Opens an earlier run to go on with it. */
    static RunLog reopen(Path folder) throws IOException {
        FileChannel lockFile = lock(folder);
        try {
            removeHalfLine(folder.resolve(LOG));
            List<Event> events = read(folder);
            if (events.isEmpty()) {
                throw new IllegalArgumentException("The log of this run is empty.");
            }
            if (events.getLast() instanceof Event.Ended ended && ended.finished()) {
                throw new IllegalArgumentException("That run is finished, so there is nothing to continue.");
            }
            var log = new RunLog(folder, lockFile, ((Event.Started) events.getFirst()).start());
            if (log.start().command() == Start.Command.EVAL) {
                throw new IllegalArgumentException("An eval cannot be continued. Run the task again.");
            }
            events.forEach(log::replay);
            log.append(new Event.Continued(now()));
            return log;
        } catch (IOException | RuntimeException e) {
            lockFile.close();
            throw e;
        }
    }

    /** Opens the log of one step of a run, whether it is new, stopped early or was finished. */
    static RunLog openStep(Path folder, Start start) throws IOException {
        if (!isIn(folder)) {
            return create(folder, start);
        }
        FileChannel lockFile = lock(folder);
        try {
            removeHalfLine(folder.resolve(LOG));
            var log = new RunLog(folder, lockFile, start);
            read(folder).forEach(log::replay);
            log.append(new Event.Continued(now()));
            return log;
        } catch (IOException | RuntimeException e) {
            lockFile.close();
            throw e;
        }
    }

    static boolean isIn(Path folder) {
        return Files.exists(folder.resolve(LOG));
    }

    /** Brings back what was in memory when the event was written. */
    private void replay(Event event) {
        switch (event) {
            case Event.Said said -> super.add(said.message(), said.tokens());
            case Event.Noted noted -> super.replaceStartWith(new Notes(noted.covers(), noted.text()));
            case Event.Wrote wrote -> written.add(wrote.file());
            case Event.Started _, Event.Continued _, Event.Called _, Event.Ended _ -> {}
        }
    }

    public String id() {
        return folder.getFileName().toString();
    }

    public Start start() {
        return start;
    }

    /** Where this run may keep other files. */
    public Path folder() {
        return folder;
    }

    /** The files that the agent wrote before the run was continued. */
    public List<String> writtenEarlier() {
        return List.copyOf(written);
    }

    @Override
    public void add(Message message, long tokens) {
        super.add(message, tokens);
        append(Event.Said.of(message, tokens));
    }

    @Override
    public void replaceStartWith(Notes notes) {
        super.replaceStartWith(notes);
        append(new Event.Noted(notes.covers(), notes.text()));
    }

    @Override
    public void onReply(int call, long read, long cached, long written, double spent, String text) {
        append(new Event.Called(read, cached, written, spent - spentThisTime));
        spentThisTime = spent;
    }

    /** Nothing to do, because the results arrive in the transcript. */
    @Override
    public void onToolResult(String tool, String input, String result, boolean failed) {}

    public void willWrite(String file) {
        append(new Event.Wrote(file));
    }

    public void end(boolean finished, String summary) {
        append(new Event.Ended(finished, summary));
    }

    @Override
    public void close() throws IOException {
        lockFile.close();
    }

    private void append(Event event) {
        try {
            Files.writeString(folder.resolve(LOG), JSON.writeValueAsString(event) + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("The log of this run could not be written", e);
        }
    }

    /** Every event so far. A line that is still being written is left out. */
    static List<Event> read(Path folder) throws IOException {
        String all = Files.readString(folder.resolve(LOG));
        try {
            return all.substring(0, all.lastIndexOf('\n') + 1).lines()
                    .map(line -> JSON.readValue(line, Event.class)).toList();
        } catch (JacksonException e) {
            throw new IOException("the log " + folder.resolve(LOG) + " is damaged");
        }
    }

    /** What is left if the program was killed in the middle of writing. */
    private static void removeHalfLine(Path log) throws IOException {
        byte[] all = Files.readAllBytes(log);
        int end = all.length;
        while (end > 0 && all[end - 1] != '\n') {
            end--;
        }
        if (end < all.length) {
            Files.write(log, Arrays.copyOf(all, end));
        }
    }

    static boolean isOpen(Path folder) throws IOException {
        try (var _ = lock(folder)) {
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    /** The system releases the lock when the program ends, also after a crash. */
    private static FileChannel lock(Path folder) throws IOException {
        var file = FileChannel.open(folder.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock;
        try {
            lock = file.tryLock();
        } catch (OverlappingFileLockException e) {
            lock = null;
        } catch (IOException e) {
            file.close();
            throw e;
        }
        if (lock == null) {
            file.close();
            throw new IllegalArgumentException("That run is still going, in another window perhaps.");
        }
        return file;
    }

    private static String now() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString();
    }
}
