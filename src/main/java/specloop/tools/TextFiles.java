package specloop.tools;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Reads files that are text and of a reasonable size. */
final class TextFiles {

    private static final long MAX_BYTES = 2_000_000;
    private static final int MAX_LINE = 500;

    private TextFiles() {}

    static List<String> lines(Path file, String shownAs) throws ToolException {
        try {
            if (Files.size(file) > MAX_BYTES) {
                throw new ToolException(shownAs + " is too large to read.");
            }
            return Files.readString(file).lines().toList();
        } catch (CharacterCodingException e) {
            throw new ToolException(shownAs + " is not a text file.");
        } catch (IOException e) {
            throw new ToolException(shownAs + " could not be read.");
        }
    }

    /** Long lines, as in minified files, would fill the conversation for little gain. */
    static String shorten(String line) {
        return line.length() <= MAX_LINE ? line : line.substring(0, MAX_LINE) + " [line cut]";
    }
}
