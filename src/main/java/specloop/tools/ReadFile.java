package specloop.tools;

import static specloop.model.ToolSpec.Type.INTEGER;
import static specloop.model.ToolSpec.Type.STRING;

import java.nio.file.Files;
import java.util.List;
import specloop.model.ToolSpec;

public final class ReadFile implements Tool {

    private static final int LIMIT = 400;

    private final Workspace workspace;

    public ReadFile(Workspace workspace) {
        this.workspace = workspace;
    }

    @Override
    public ToolSpec spec() {
        return new ToolSpec(
                "read_file",
                "Reads a text file, with line numbers. Shows up to " + LIMIT + " lines at a time.",
                List.of(
                        new ToolSpec.Parameter("path", STRING, "Relative to the project.", true),
                        new ToolSpec.Parameter(
                                "start_line", INTEGER, "First line to show. Default: 1.", false)));
    }

    @Override
    public String run(ToolInput input) throws ToolException {
        var file = workspace.resolve(input.text("path"));
        String name = workspace.display(file);
        if (!Files.isRegularFile(file)) {
            throw new ToolException(name + " is not a file. Use list_files.");
        }
        var lines = TextFiles.lines(file, name);
        if (lines.isEmpty()) {
            return "The file is empty.";
        }
        int start = input.number("start_line", 1);
        if (start < 1 || start > lines.size()) {
            throw new ToolException(name + " has lines 1 to " + lines.size() + ".");
        }
        int end = Math.min(lines.size(), start - 1 + LIMIT);
        var text = new StringBuilder();
        for (int number = start; number <= end; number++) {
            text.append(number).append(": ")
                    .append(TextFiles.shorten(lines.get(number - 1))).append('\n');
        }
        if (end < lines.size()) {
            text.append("[").append(lines.size() - end).append(" more lines. Continue with start_line ")
                    .append(end + 1).append(".]");
        }
        return text.toString();
    }
}
