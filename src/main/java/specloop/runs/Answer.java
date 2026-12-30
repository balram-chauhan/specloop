package specloop.runs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import specloop.tools.ToolException;
import tools.jackson.databind.json.JsonMapper;

/**
 * What an agent hands in with a tool, kept in a file. If the program stops right after that, the
 * answer is still there.
 */
public final class Answer<T> {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Path file;
    private final Class<T> type;

    Answer(Path file, Class<T> type) {
        this.file = file;
        this.type = type;
    }

    public void set(T value) {
        try {
            write(value);
        } catch (IOException e) {
            throw new ToolException("The answer could not be saved.");
        }
    }

    public T get() throws IOException {
        return JSON.readValue(Files.readString(file), type);
    }

    boolean exists() {
        return Files.exists(file);
    }

    /** All or nothing: a crash cannot leave half a file. */
    void write(T value) throws IOException {
        Path half = file.resolveSibling(file.getFileName() + ".half");
        Files.writeString(half, JSON.writeValueAsString(value));
        Files.move(half, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
