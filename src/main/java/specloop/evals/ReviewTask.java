package specloop.evals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import specloop.review.Judged;
import specloop.review.Judged.Verdict;

/**
 * One change for the reviewers. Its folder holds:
 *
 * <ul>
 *   <li>{@code before/} and {@code after/}: the project without and with the change
 *   <li>{@code expect.txt}: where the planted bugs are. It is empty if the change is clean
 * </ul>
 *
 * <p>A line {@code bug: A.java 5-9 | B.java 1-4} is a bug that has to be found, in one of these places.
 * A line {@code fine: Tests.java 1-20} is a place where a finding is neither needed nor wrong.
 */
public record ReviewTask(String name, Path before, Path after, List<String> bugs, List<String> fine) {

    public static List<ReviewTask> load(Path folder) throws IOException {
        try (var entries = Files.list(folder)) {
            var tasks = new ArrayList<ReviewTask>();
            for (Path each : entries.filter(e -> Files.exists(e.resolve("expect.txt"))).sorted().toList()) {
                var lines = Files.readAllLines(each.resolve("expect.txt"));
                tasks.add(new ReviewTask(each.getFileName().toString(), each.resolve("before"),
                        each.resolve("after"), after("bug: ", lines), after("fine: ", lines)));
            }
            return tasks;
        }
    }

    private static List<String> after(String start, List<String> lines) {
        return lines.stream().filter(line -> line.startsWith(start))
                .map(line -> line.substring(start.length()).strip()).toList();
    }

    /** What the reviewers got wrong. Empty if they did well. */
    public List<String> mistakes(List<Judged> found) {
        var mistakes = new ArrayList<String>();
        for (String bug : bugs) {
            var hits = found.stream().filter(f -> isAt(f, bug)).toList();
            if (hits.stream().noneMatch(Judged::mustBeFixed)) {
                mistakes.add("Missed the bug at " + bug + hits.stream()
                        .map(hit -> hit.verdict() == Verdict.CONFIRMED ? ". A reviewer saw it as not serious"
                                : ". A reviewer found it, but the verifier said " + hit.verdict() + ": " + hit.reason())
                        .findFirst().orElse(""));
            }
        }
        for (Judged f : found) {
            if (f.mustBeFixed() && Stream.concat(bugs.stream(), fine.stream()).noneMatch(place -> isAt(f, place))) {
                mistakes.add("False alarm: " + f);
            }
        }
        return mistakes;
    }

    private static boolean isAt(Judged judged, String places) {
        for (String place : places.split("\\|")) {
            String[] parts = place.strip().split("[ -]");
            int line = judged.finding().line();
            if (judged.finding().file().equals(parts[0]) && line >= Integer.parseInt(parts[1])
                    && line <= Integer.parseInt(parts[2])) {
                return true;
            }
        }
        return false;
    }
}
