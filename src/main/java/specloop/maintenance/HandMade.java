package specloop.maintenance;

import java.util.ArrayList;
import java.util.List;
import specloop.change.Diff;
import specloop.change.Git;
import specloop.requirements.Store;

/**
 * Changes to the code that nobody compared with the requirements yet. What {@code build} and {@code
 * change} wrote is left out: it was made for a request, by an author called specloop.
 *
 * @param titles one line for each commit
 * @param diff the changes themselves
 */
public record HandMade(List<String> titles, String diff) {

    /** Remembers up to where the changes were compared. It stays in this copy of the project. */
    private static final String MARK = "refs/specloop/compared";

    /** The commit from which on nothing was compared yet, or null if there are no requirements. */
    public static String start(Git git) {
        if (git.succeeds("merge-base", "--is-ancestor", MARK, "HEAD")) {
            return git.run("rev-parse", MARK);
        }
        // The first time, or in a new clone: whoever approved the requirements knew the code of that day.
        String approved = git.run("log", "-1", "--format=%H", "--", Store.APPROVED);
        return approved.isEmpty() ? null : approved;
    }

    static void markCompared(Git git, String commit) {
        git.run("update-ref", MARK, commit);
    }

    /** Oldest first. */
    public static HandMade between(Git git, String start, String end) {
        var titles = new ArrayList<String>();
        var diffs = new ArrayList<String>();
        for (String line : git.run("log", "--reverse", "--no-merges", "--format=%H %h %an%x09%s", start + ".." + end)
                .lines().toList()) {
            String commit = line.substring(0, line.indexOf(' '));
            String shown = line.substring(line.indexOf(' ') + 1).replace("\t", ": ");
            boolean ours = line.substring(0, line.indexOf('\t')).endsWith(" " + Git.AUTHOR);
            String diff = ours ? "" : Diff.between(git, commit + "~1", commit, Store.APPROVED);
            if (!diff.isEmpty()) {
                titles.add(shown);
                diffs.add("Commit " + shown + "\n" + diff);
            }
        }
        return new HandMade(titles, String.join("\n\n", diffs));
    }
}
