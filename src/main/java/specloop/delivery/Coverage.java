package specloop.delivery;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import specloop.change.Git;
import specloop.requirements.Criterion;
import specloop.requirements.Requirements;

/**
 * Which tests name which points of the requirements. No agent is involved. This cannot tell whether a
 * test really checks what it names: the requirements reviewer looks at that.
 *
 * @param places for each id, the lines in test files that name it
 * @param hasTests whether there are any test files at all
 */
public record Coverage(Map<String, List<String>> places, boolean hasTests) {

    /** REQ-001.2, or REQ_001_2 inside a name such as {@code refuses_REQ_001_2}. */
    private static final Pattern ID = Pattern.compile("(?<![A-Za-z0-9])REQ[-_](\\d{3,9})[._](\\d{1,9})(?!\\d)");
    private static final Pattern WORD = Pattern.compile("[A-Z]?[a-z]+|[A-Z]+(?![a-z])");
    private static final Set<String> TEST_WORDS = Set.of("test", "tests", "spec", "specs");

    /** Looks at the files that git knows. */
    public static Coverage of(Path root) throws IOException {
        var places = new TreeMap<String, List<String>>();
        boolean hasTests = false;
        for (String name : new Git(root).run("ls-files").lines().toList()) {
            Path file = root.resolve(name);
            if (!isTest(name) || !Files.isRegularFile(file)) {
                continue;
            }
            hasTests = true;
            // Every byte is a character here, so this cannot fail. An id has only plain ones.
            var lines = Files.readString(file, StandardCharsets.ISO_8859_1).lines().toList();
            for (int i = 0; i < lines.size(); i++) {
                var id = ID.matcher(lines.get(i));
                while (id.find()) {
                    places.computeIfAbsent("REQ-" + id.group(1) + "." + id.group(2), _ -> new ArrayList<>())
                            .add(name + ":" + (i + 1));
                }
            }
        }
        return new Coverage(places, hasTests);
    }

    /** A file is a test if "test" or "spec" is a word in its path: PagesTest.java, tests/pages.py. */
    static boolean isTest(String path) {
        return WORD.matcher(path).results().anyMatch(word -> TEST_WORDS.contains(word.group().toLowerCase()));
    }

    /** Points that no test names. */
    public List<Criterion> missing(Requirements requirements) {
        return points(requirements).stream().filter(point -> !places.containsKey(point.id())).toList();
    }

    /** What is wrong, in words. Empty if every point has a test and no test names an old point. */
    public List<String> problems(Requirements requirements) {
        var problems = new ArrayList<String>();
        for (var point : missing(requirements)) {
            problems.add("No test names " + point.id() + ": " + point.text());
        }
        var valid = points(requirements).stream().map(Criterion::id).toList();
        places.forEach((id, where) -> {
            if (!valid.contains(id)) {
                String text = requirements.removed().stream().filter(c -> c.id().equals(id))
                        .map(c -> " (it said: " + c.text() + ")").findFirst().orElse("");
                problems.add(id + " is no longer a requirement" + text + ", but tests name it: "
                        + String.join(", ", where) + ". Update or remove those tests, and the code if needed.");
            }
        });
        return problems;
    }

    static List<Criterion> points(Requirements requirements) {
        return requirements.all().stream().flatMap(r -> r.criteria().stream()).toList();
    }
}
