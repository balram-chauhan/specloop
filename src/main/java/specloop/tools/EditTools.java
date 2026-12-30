package specloop.tools;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/** Changing the project. An agent that is not given this object cannot change anything. */
public final class EditTools {

    private final Workspace workspace;
    private final Set<String> changed = new TreeSet<>();

    private final Consumer<String> beforeWriting;

    /**
     * @param earlier files that were written before this run was continued
     * @param beforeWriting told the name of each file, before it is touched
     */
    public EditTools(Workspace workspace, Collection<String> earlier, Consumer<String> beforeWriting) {
        this.workspace = workspace;
        this.changed.addAll(earlier);
        this.beforeWriting = beforeWriting;
    }

    /** Every file written so far, relative to the project. */
    public Set<String> changedFiles() {
        return Collections.unmodifiableSet(changed);
    }

    @Tool(name = "replace_text", resultConverter = PlainText.class, description = """
            Replaces one piece of text in a file. Use this to change an existing file. Include \
            enough of the surrounding lines for the old text to occur only once.""")
    public String replaceText(
            @ToolParam(description = "Relative to the project.") String path,
            @ToolParam(description = "The text to replace, exactly as in the file, without line numbers.")
            String oldText,
            @ToolParam(description = "The text to put in its place. Empty to delete.") String newText) {
        var file = workspace.resolveForWriting(Arguments.required("path", path));
        String name = workspace.display(file);
        String before = read(file, name);
        String old = Arguments.required("oldText", oldText);
        String replacement = newText == null ? "" : newText;
        if (before.contains("\r\n") && !old.contains("\r\n")) {
            // Files from Windows end their lines differently. The model cannot see that.
            old = old.replace("\n", "\r\n");
            replacement = replacement.replace("\r\n", "\n").replace("\n", "\r\n");
        }

        int first = before.indexOf(old);
        if (first < 0) {
            throw new ToolException("That text is not in " + name + ". Read the file again.");
        }
        if (before.indexOf(old, first + 1) >= 0) {
            throw new ToolException("That text occurs more than once in " + name
                    + ". Include more of the lines around it.");
        }
        write(file, name, before.substring(0, first) + replacement + before.substring(first + old.length()));
        return "Changed " + name + ".";
    }

    @Tool(name = "write_file", resultConverter = PlainText.class, description = """
            Creates a file, or replaces all of an existing one. To change part of a file, use \
            replace_text.""")
    public String writeFile(
            @ToolParam(description = "Relative to the project.") String path,
            @ToolParam(description = "The whole content of the file.") String content) {
        var file = workspace.resolveForWriting(Arguments.required("path", path));
        if (content == null) {
            throw new ToolException("'content' is required.");
        }
        boolean existed = Files.exists(file);
        String name = workspace.display(file);
        write(file, name, content);
        return (existed ? "Replaced " : "Created ") + name + ".";
    }

    private static String read(Path file, String name) {
        if (!Files.exists(file)) {
            throw new ToolException("There is no file called " + name + ".");
        }
        try {
            return Files.readString(file);
        } catch (CharacterCodingException e) {
            throw new ToolException(name + " is not a text file.");
        } catch (IOException e) {
            throw new ToolException(name + " could not be read.");
        }
    }

    private void write(Path file, String name, String content) {
        if (!changed.contains(name)) {
            beforeWriting.accept(name);
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content);
        } catch (IOException e) {
            throw new ToolException(name + " could not be written.");
        }
        changed.add(name);
    }
}
