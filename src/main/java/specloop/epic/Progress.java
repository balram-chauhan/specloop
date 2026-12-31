package specloop.epic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * How far an epic is. It is saved after every step, so the work can stop anywhere and go on later.
 *
 * @param all every part that was started, in the order in which that happened
 */
public record Progress(List<Entry> all) {

    static final String FILE = "progress.json";
    static final Progress NONE = new Progress(List.of());

    private static final JsonMapper JSON =
            JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    public enum State {
        /** An agent is at work, and there is no pull request yet. */
        BUILDING,
        /** The pull request waits for a person. */
        OPEN,
        MERGED
    }

    /**
     * @param part as it was when the work began. Later changes in the plan do not reach it
     * @param requirement the id of its points in the requirements of the repository, such as REQ-004
     * @param branch the branch on GitHub
     * @param run the build that is not finished yet, or null
     * @param pull the number of the pull request, or 0
     * @param url where to look at it, or null
     * @param seen the comments that were taken into account, by id
     * @param during the comments that the unfinished build is about
     */
    public record Entry(Part part, String requirement, State state, String branch, String run, int pull, String url,
            List<String> seen, List<String> during) {

        Entry building(String newRun, List<String> comments) {
            return new Entry(part, requirement, state, branch, newRun, pull, url, seen, comments);
        }

        /** The unfinished build came to nothing, so its comments are still to do. */
        Entry withoutRun() {
            return new Entry(part, requirement, state, branch, null, pull, url, seen, List.of());
        }

        Entry open(GitHub.Pull opened) {
            var all = new ArrayList<>(seen);
            all.addAll(during);
            return new Entry(part, requirement, State.OPEN, branch, null, opened.number(), opened.url(),
                    List.copyOf(all), List.of());
        }

        Entry merged() {
            return new Entry(part, requirement, State.MERGED, branch, null, pull, url, seen, List.of());
        }
    }

    static Progress read(Path folder) throws IOException {
        Path file = folder.resolve(FILE);
        if (!Files.exists(file)) {
            return NONE;
        }
        try {
            return new Progress(List.of(JSON.readValue(Files.readString(file), Entry[].class)));
        } catch (JacksonException e) {
            throw new IllegalArgumentException(FILE + " could not be read: " + e.getOriginalMessage());
        }
    }

    String write() {
        return JSON.writeValueAsString(all) + "\n";
    }

    /** Null if the part was not started. */
    public Entry of(String part) {
        return all.stream().filter(e -> e.part().id().equals(part)).findFirst().orElse(null);
    }

    boolean isMerged(String part) {
        return of(part) != null && of(part).state() == State.MERGED;
    }

    Progress with(Entry entry) {
        var changed = new ArrayList<>(all);
        changed.replaceAll(e -> e.part().id().equals(entry.part().id()) ? entry : e);
        if (!changed.contains(entry)) {
            changed.add(entry);
        }
        return new Progress(List.copyOf(changed));
    }

    Progress without(Entry entry) {
        return new Progress(all.stream().filter(e -> !e.part().id().equals(entry.part().id())).toList());
    }
}
