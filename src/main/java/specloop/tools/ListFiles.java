package specloop.tools;

import static specloop.model.ToolSpec.Type.STRING;

import java.nio.file.Files;
import java.util.List;
import java.util.stream.Collectors;
import specloop.model.ToolSpec;

public final class ListFiles implements Tool {

    private static final int LIMIT = 500;

    private final Workspace workspace;

    public ListFiles(Workspace workspace) {
        this.workspace = workspace;
    }

    @Override
    public ToolSpec spec() {
        return new ToolSpec(
                "list_files",
                "Lists every file under a folder, including subfolders. Start here to see how the "
                        + "project is laid out.",
                List.of(new ToolSpec.Parameter(
                        "folder", STRING, "Relative to the project. Default: all of it.", false)));
    }

    @Override
    public String run(ToolInput input) throws ToolException {
        var folder = workspace.resolve(input.text("folder", "."));
        if (!Files.isDirectory(folder)) {
            throw new ToolException(workspace.display(folder) + " is a file. Use read_file.");
        }
        var files = workspace.filesUnder(folder);
        if (files.isEmpty()) {
            return "No files.";
        }
        String listing = files.stream()
                .limit(LIMIT)
                .map(workspace::display)
                .collect(Collectors.joining("\n"));
        return files.size() <= LIMIT
                ? listing
                : listing + "\n[" + (files.size() - LIMIT) + " more. List a subfolder to see them.]";
    }
}
