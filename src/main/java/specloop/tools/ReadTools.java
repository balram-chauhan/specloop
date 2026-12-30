package specloop.tools;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * Looking at the project. Spring AI builds the description that the model sees from the annotations
 * and the method's parameters.
 */
public final class ReadTools {

    private static final int MAX_FILES = 500;
    private static final int MAX_LINES = 400;
    private static final int MAX_MATCHES = 100;

    private final Workspace workspace;

    public ReadTools(Workspace workspace) {
        this.workspace = workspace;
    }

    @Tool(name = "list_files", resultConverter = PlainText.class, description = """
            Lists every file under a folder, including subfolders. Start here to see how the \
            project is laid out.""")
    public String listFiles(
            @ToolParam(required = false, description = "Relative to the project. Default: all of it.")
            String folder) {
        var start = workspace.resolve(orAll(folder));
        if (!Files.isDirectory(start)) {
            throw new ToolException(workspace.display(start) + " is a file. Use read_file.");
        }
        var files = workspace.filesUnder(start);
        if (files.isEmpty()) {
            return "No files.";
        }
        String listing = files.stream()
                .limit(MAX_FILES)
                .map(workspace::display)
                .collect(Collectors.joining("\n"));
        return files.size() <= MAX_FILES
                ? listing
                : listing + "\n[" + (files.size() - MAX_FILES) + " more. List a subfolder to see them.]";
    }

    @Tool(name = "read_file", resultConverter = PlainText.class, description = """
            Reads a text file. Each line starts with its number, which is not part of the file. \
            Shows up to 400 lines at a time.""")
    public String readFile(
            @ToolParam(description = "Relative to the project.") String path,
            @ToolParam(required = false, description = "First line to show. Default: 1.")
            Integer startLine,
            @ToolParam(required = false, description = "Last line to show. Default: as many as fit.")
            Integer endLine) {
        var file = workspace.resolve(Arguments.required("path", path));
        String name = workspace.display(file);
        if (!Files.isRegularFile(file)) {
            throw new ToolException(name + " is not a file. Use list_files.");
        }
        var lines = TextFiles.lines(file, name);
        if (lines.isEmpty()) {
            return "The file is empty.";
        }
        int start = startLine == null ? 1 : startLine;
        if (start < 1 || start > lines.size()) {
            throw new ToolException(name + " has lines 1 to " + lines.size() + ".");
        }
        if (endLine != null && endLine < start) {
            throw new ToolException("endLine must not be before startLine, which is " + start + ".");
        }
        int wanted = endLine == null ? lines.size() : Math.min(lines.size(), endLine);
        int end = Math.min(wanted, start - 1 + MAX_LINES);
        var text = new StringBuilder();
        for (int number = start; number <= end; number++) {
            text.append(number).append(": ")
                    .append(TextFiles.shorten(lines.get(number - 1))).append('\n');
        }
        if (end < lines.size()) {
            text.append("[").append(lines.size() - end).append(" more lines. Continue with startLine ")
                    .append(end + 1).append(".]");
        }
        return text.toString();
    }

    @Tool(name = "search_files", resultConverter = PlainText.class, description = """
            Finds lines that contain some text, in every file. Upper and lower case are the same. \
            Use it to find where something is defined or used.""")
    public String searchFiles(
            @ToolParam(description = "The exact text to find, not a pattern.") String text,
            @ToolParam(required = false, description = "Where to look. Default: everywhere.")
            String folder) {
        String wanted = Arguments.required("text", text).toLowerCase(Locale.ROOT);
        var matches = new ArrayList<String>();
        for (var file : workspace.filesUnder(workspace.resolve(orAll(folder)))) {
            String name = workspace.display(file);
            List<String> lines;
            try {
                lines = TextFiles.lines(file, name);
            } catch (ToolException e) {
                continue; // Images and the like. One unreadable file should not end the search.
            }
            for (int i = 0; i < lines.size(); i++) {
                if (!lines.get(i).toLowerCase(Locale.ROOT).contains(wanted)) {
                    continue;
                }
                if (matches.size() == MAX_MATCHES) {
                    matches.add("[Stopped at " + MAX_MATCHES + " matches. Search for something narrower.]");
                    return String.join("\n", matches);
                }
                matches.add(name + ":" + (i + 1) + ": " + TextFiles.shorten(lines.get(i).strip()));
            }
        }
        return matches.isEmpty() ? "No matches." : String.join("\n", matches);
    }

    private static String orAll(String folder) {
        return folder == null || folder.isBlank() ? "." : folder;
    }
}
