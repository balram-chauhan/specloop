import java.util.List;

/** The command that shows the history of a branch. The name of the branch comes from a web page. */
class History {

    /** For ProcessBuilder, so there is no shell that could read the name as a command. */
    static List<String> command(String branch) {
        if (!branch.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("Bad branch name");
        }
        return List.of("git", "log", "--oneline", "refs/heads/" + branch);
    }
}
