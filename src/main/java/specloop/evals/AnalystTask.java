package specloop.evals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import specloop.requirements.Criterion;
import specloop.requirements.Draft;

/**
 * One sample request for the analyst. Its folder holds:
 *
 * <ul>
 *   <li>{@code request.txt}: what the person says. Empty means that they edited the draft themselves
 *   <li>{@code project/}: what is there already, if anything
 *   <li>{@code change/}: for maintenance, files that a person changed by hand afterwards. Then there is
 *       no request
 *   <li>{@code expect.txt}: what a good result has to meet, one rule on each line
 *   <li>{@code good.json} and {@code bad.json}: a result that meets the rules and one that does not, to
 *       check that the rules are sound
 * </ul>
 *
 * The rules look for exact values and ids, which a good result must contain however it is worded.
 */
public record AnalystTask(String name, String request, Path folder, List<String> rules) {

    public static List<AnalystTask> load(Path folder) throws IOException {
        try (var entries = Files.list(folder)) {
            var tasks = new ArrayList<AnalystTask>();
            for (Path each : entries.filter(e -> Files.exists(e.resolve("expect.txt"))).sorted().toList()) {
                tasks.add(new AnalystTask(each.getFileName().toString(),
                        Files.readString(each.resolve("request.txt")).strip(), each,
                        Files.readAllLines(each.resolve("expect.txt")).stream()
                                .map(String::strip).filter(line -> !line.isEmpty()).toList()));
            }
            return tasks;
        }
    }

    /** The rules that a result breaks. Empty means that it is good. */
    public List<String> broken(Draft draft) {
        return rules.stream().filter(rule -> !meets(rule, draft)).toList();
    }

    private static boolean meets(String rule, Draft draft) {
        String[] parts = rule.split(":\\s*", 2);
        String what = parts.length < 2 ? "" : parts[1];
        var all = draft.requirements().all();
        List<Criterion> points = all.stream().flatMap(r -> r.criteria().stream()).toList();
        List<String> texts = points.stream().map(Criterion::text).toList();
        return switch (parts[0]) {
            case "a point says" -> any(texts, what);
            case "no point says" -> !any(texts, what);
            case "a question says" -> any(draft.questions(), what);
            case "technology says" -> any(draft.requirements().technology(), what);
            case "questions at most" -> draft.questions().size() <= Integer.parseInt(what);
            case "points at most" -> points.size() <= Integer.parseInt(what);
            case "requirements at most" -> all.size() <= Integer.parseInt(what);
            case "keeps" -> points.stream().anyMatch(c -> c.id().equals(what));
            case "drops" -> points.stream().noneMatch(c -> c.id().equals(what));
            default -> throw new IllegalArgumentException("Unknown rule: " + rule);
        };
    }

    private static boolean any(List<String> texts, String pattern) {
        var compiled = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE);
        return texts.stream().anyMatch(text -> compiled.matcher(text).find());
    }
}
