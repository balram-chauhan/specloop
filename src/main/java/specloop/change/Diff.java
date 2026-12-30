package specloop.change;

import java.util.ArrayList;
import java.util.List;
import specloop.tools.Workspace;

/** A change as text for an agent. Files that no agent may see are left out. */
public final class Diff {

    private static final int MAX = 60_000;

    private Diff() {}

    /**
     * @param without a file that the agent gets in another way
     * @return empty if nothing is left to show
     */
    public static String between(Git git, String base, String head, String without) {
        var files = git.run("diff", "--no-renames", "--name-only", base, head).lines()
                .filter(name -> !name.equals(without) && Workspace.mayBeRead(name)).toList();
        if (files.isEmpty()) {
            return "";
        }
        var command = new ArrayList<>(List.of("--literal-pathspecs", "diff", "--no-renames", "--no-ext-diff",
                "--no-textconv", base, head, "--"));
        command.addAll(files);
        String diff = git.run(command.toArray(String[]::new));
        return diff.length() <= MAX ? diff : diff.substring(0, MAX)
                + "\n[The rest is left out. Read these files yourself: " + String.join(", ", files) + "]";
    }
}
