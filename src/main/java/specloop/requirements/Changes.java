package specloop.requirements;

import java.util.List;
import java.util.stream.Collectors;

/** What is different between two versions, for a person to check. */
public final class Changes {

    private Changes() {}

    /** Empty if nothing changed. A plus is new, a minus is gone. */
    public static String between(Requirements before, Requirements after) {
        var out = new StringBuilder();
        if (!before.technology().equals(after.technology())) {
            out.append("  Technology\n");
            before.technology().stream().filter(t -> !after.technology().contains(t))
                    .forEach(t -> out.append("    - ").append(t).append('\n'));
            after.technology().stream().filter(t -> !before.technology().contains(t))
                    .forEach(t -> out.append("    + ").append(t).append('\n'));
        }
        for (var now : after.all()) {
            var was = before.find(now.id());
            if (was == null) {
                out.append("+ ").append(now.id()).append(": ").append(now.title()).append('\n');
                describe("  ", now.description(), out);
                now.criteria().forEach(c -> point('+', c, out));
            } else if (!was.equals(now)) {
                out.append("  ").append(now.id()).append(": ").append(now.title());
                out.append(was.title().equals(now.title()) ? "" : "   (was: " + was.title() + ")").append('\n');
                if (!was.description().equals(now.description())) {
                    describe("- ", was.description(), out);
                    describe("+ ", now.description(), out);
                }
                missingIn(now.criteria(), was.criteria()).forEach(c -> point('-', c, out));
                missingIn(was.criteria(), now.criteria()).forEach(c -> point('+', c, out));
            }
        }
        for (var was : before.all()) {
            if (after.find(was.id()) == null) {
                out.append("- ").append(was.id()).append(": ").append(was.title()).append('\n');
                was.criteria().forEach(c -> point('-', c, out));
            }
        }
        return out.toString();
    }

    private static List<Criterion> missingIn(List<Criterion> here, List<Criterion> from) {
        return from.stream().filter(c -> !here.contains(c)).toList();
    }

    private static void describe(String sign, String description, StringBuilder out) {
        if (!description.isEmpty()) {
            out.append(description.lines().filter(line -> !line.isBlank())
                    .map(line -> "    " + sign + line + "\n").collect(Collectors.joining()));
        }
    }

    private static void point(char sign, Criterion c, StringBuilder out) {
        out.append("    ").append(sign).append(' ').append(c.id()).append(": ").append(c.text()).append('\n');
    }
}
