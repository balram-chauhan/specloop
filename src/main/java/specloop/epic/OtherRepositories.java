package specloop.epic;

import java.io.IOException;
import java.nio.file.Path;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import specloop.tools.PlainText;
import specloop.tools.ReadTools;
import specloop.tools.Workspace;

/** Lets an agent that works in one repository look at the others, but never change them. */
public final class OtherRepositories {

    private final ReadTools files;

    /** @param folder with a copy of each */
    public OtherRepositories(Path folder) throws IOException {
        this.files = new ReadTools(new Workspace(folder));
    }

    @Tool(name = "list_other_files", resultConverter = PlainText.class, description = """
            Lists files of the other repositories of this product. Each path starts with the name of the \
            repository.""")
    public String list(@ToolParam(required = false, description = "Default: all of them.") String folder) {
        return files.listFiles(folder);
    }

    @Tool(name = "read_other_file", resultConverter = PlainText.class, description = """
            Reads a file of another repository, up to 400 lines at a time. You cannot change it.""")
    public String read(
            @ToolParam(description = "Starts with the name of the repository.") String path,
            @ToolParam(required = false, description = "First line to show. Default: 1.") Integer startLine,
            @ToolParam(required = false, description = "Last line to show.") Integer endLine) {
        return files.readFile(path, startLine, endLine);
    }

    @Tool(name = "search_other_files", resultConverter = PlainText.class, description = """
            Finds lines that contain some text in the other repositories, such as the address of a service.""")
    public String search(
            @ToolParam(description = "The exact text to find, not a pattern.") String text,
            @ToolParam(required = false, description = "Where to look. Default: everywhere.") String folder) {
        return files.searchFiles(text, folder);
    }
}
