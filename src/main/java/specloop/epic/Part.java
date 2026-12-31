package specloop.epic;

import java.util.List;

/**
 * One pull request of an epic.
 *
 * @param id such as PART-2, or null while it has none
 * @param repository the one repository that it changes
 * @param fulfils the points of the epic that it helps to fulfil, such as REQ-001.2
 * @param replaces points of that repository's own requirements that no longer hold after it
 * @param after the parts that must be merged before this one can begin. All others are built at the same time
 * @param details what to build, for a developer who has not seen the discussion
 * @param points what the repository does after it, each in words that a test can check
 */
public record Part(String id, String title, String repository, List<String> fulfils, List<String> replaces,
        List<String> after, String details, List<String> points) {

    public Part {
        after = after == null ? List.of() : after;
    }
}
