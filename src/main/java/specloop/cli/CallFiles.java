package specloop.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import specloop.model.Wire;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Prints every request and response in full, and saves them with the run, one file for each. */
final class CallFiles implements Wire {

    static final String FOLDER = "calls";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final PrintStream out;
    private Path folder;
    private int number;

    CallFiles(PrintStream out) {
        this.out = out;
    }

    /** Call this before the first request. A continued run goes on counting where it stopped. */
    void saveIn(Path run) throws IOException {
        folder = Files.createDirectories(run.resolve(FOLDER));
        try (var files = Files.list(folder)) {
            number = (int) files.filter(file -> file.toString().endsWith("-request.json")).count();
        }
    }

    @Override
    public void sent(String url, String body) {
        number++;
        write("request " + number + ", sent to " + url, "%03d-request.json".formatted(number), body);
    }

    @Override
    public void received(int status, String body) {
        write("response " + number + ", status " + status,
                "%03d-response-%d.json".formatted(number, status), body);
    }

    private void write(String title, String file, String body) {
        String text = readable(body);
        out.printf("%n===== %s =====%n%s%n", title, text);
        try {
            Files.writeString(folder.resolve(file), text + "\n");
        } catch (IOException e) {
            throw new UncheckedIOException("The calls of this run could not be saved", e);
        }
    }

    /** The same JSON with line breaks and spaces. An error can also be plain text. */
    private static String readable(String body) {
        try {
            return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(JSON.readTree(body));
        } catch (JacksonException e) {
            return body;
        }
    }
}
