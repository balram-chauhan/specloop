package specloop.tools;

import static specloop.model.ToolSpec.Type.STRING;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import specloop.model.ToolSpec;

public final class SearchFiles implements Tool {

    private static final int LIMIT = 100;

    private final Workspace workspace;

    public SearchFiles(Workspace workspace) {
        this.workspace = workspace;
    }

    @Override
    public ToolSpec spec() {
        return new ToolSpec(
                "search_files",
                "Finds lines that contain some text, in every file. Upper and lower case are the "
                        + "same. Use it to find where something is defined or used.",
                List.of(
                        new ToolSpec.Parameter(
                                "text", STRING, "The exact text to find, not a pattern.", true),
                        new ToolSpec.Parameter(
                                "folder", STRING, "Where to look. Default: everywhere.", false)));
    }

    @Override
    public String run(ToolInput input) throws ToolException {
        String wanted = input.text("text").toLowerCase(Locale.ROOT);
        var matches = new ArrayList<String>();
        for (var file : workspace.filesUnder(workspace.resolve(input.text("folder", ".")))) {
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
                if (matches.size() == LIMIT) {
                    matches.add("[Stopped at " + LIMIT + " matches. Search for something narrower.]");
                    return String.join("\n", matches);
                }
                matches.add(name + ":" + (i + 1) + ": " + TextFiles.shorten(lines.get(i).strip()));
            }
        }
        return matches.isEmpty() ? "No matches." : String.join("\n", matches);
    }
}
