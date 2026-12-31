package specloop.epic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import specloop.requirements.Criterion;

/**
 * An epic as a series of pull requests. Those that do not need each other are made at the same time. It is a file that a person can
 * edit, so everything about it is checked here, whoever wrote it.
 */
public record EpicPlan(List<Part> parts) {

    static final EpicPlan NONE = new EpicPlan(List.of());
    static final int MAX_PARTS = 20;

    private static final String TITLE = "# Plan";
    private static final String NOTE = """
            <!-- Each part becomes one pull request. It begins when the parts under "After" are merged, or at once if
                 there are none. Change anything you like: words, order, or whole parts. A new part needs no id.
                 Then check it with: specloop epic show -->""";
    private static final Pattern HEADING = Pattern.compile("(?:(PART-(\\d{1,6}))\\s*:\\s*)?(.*)");
    private static final Pattern FIELD = Pattern.compile("(Repository|Fulfils|Replaces|After):\\s*(.*)");

    public String write() {
        var out = new StringBuilder(TITLE).append("\n\n").append(NOTE).append("\n");
        for (Part part : parts) {
            out.append("\n## ").append(part.id()).append(": ").append(part.title()).append("\n\n");
            out.append("Repository: ").append(part.repository()).append("\n");
            out.append("Fulfils: ").append(String.join(", ", part.fulfils())).append("\n");
            if (!part.replaces().isEmpty()) {
                out.append("Replaces: ").append(String.join(", ", part.replaces())).append("\n");
            }
            if (!part.after().isEmpty()) {
                out.append("After: ").append(String.join(", ", part.after())).append("\n");
            }
            if (!part.details().isEmpty()) {
                out.append("\n").append(part.details()).append("\n");
            }
            out.append("\n");
            part.points().forEach(point -> out.append("- ").append(point).append("\n"));
        }
        return out.toString();
    }

    /** One part of the file while it is being read. */
    private static final class Section {
        final String id;
        final String title;
        String repository = "";
        List<String> fulfils = List.of();
        List<String> replaces = List.of();
        List<String> after = List.of();
        final StringBuilder details = new StringBuilder();
        final List<String> points = new ArrayList<>();

        Section(String heading) {
            var parts = HEADING.matcher(heading);
            parts.matches();
            this.id = parts.group(1);
            this.title = parts.group(3).strip();
        }

        Part part() {
            return new Part(id, title, repository, fulfils, replaces, after, details.toString(), List.copyOf(points));
        }
    }

    /**
     * @throws IllegalArgumentException if there is something in the file that does not belong there. Leaving it
     *     out would quietly lose what a person wrote
     */
    static EpicPlan read(String file) {
        var sections = new ArrayList<Section>();
        Section current = null;
        boolean gap = false; // an empty line since the last text
        boolean note = false;
        int number = 0;
        for (String line : file.lines().toList()) {
            number++;
            String content = line.strip();
            if (note || content.startsWith("<!--")) {
                note = !content.endsWith("-->");
                continue;
            }
            if (content.isEmpty()) {
                gap = true;
                continue;
            }
            if (content.equals(TITLE)) {
                continue;
            }
            var field = FIELD.matcher(content);
            if (content.startsWith("## ")) {
                current = new Section(content.substring(3).strip());
                sections.add(current);
            } else if (current == null || content.startsWith("# ")) {
                throw wrong(number, content, "does not belong to a part. Each part starts with \"## \" and a title.");
            } else if (content.startsWith("- ") || content.startsWith("* ")) {
                current.points.add(content.substring(2).strip());
            } else if (!current.points.isEmpty()) {
                if (gap && !Character.isWhitespace(line.charAt(0))) {
                    throw wrong(number, content, "must be above the list, or start with \"- \" to be a point.");
                }
                current.points.add(current.points.removeLast() + " " + content);
            } else if (current.details.isEmpty() && field.matches()) {
                switch (field.group(1)) {
                    case "Repository" -> current.repository = field.group(2);
                    case "After" -> current.after = list(field.group(2));
                    case "Fulfils" -> current.fulfils = list(field.group(2));
                    default -> current.replaces = list(field.group(2));
                }
            } else {
                current.details.append(current.details.isEmpty() ? "" : gap ? "\n\n" : "\n").append(content);
            }
            gap = false;
        }
        return withIds(sections.stream().map(Section::part).toList(), NONE);
    }

    private static IllegalArgumentException wrong(int line, String content, String problem) {
        return new IllegalArgumentException(Epic.PLAN + ", line " + line + ": \"" + content + "\" " + problem);
    }

    private static List<String> list(String ids) {
        return Stream.of(ids.split("[,\\s]+")).filter(id -> !id.isEmpty()).toList();
    }

    /** Parts without an id get the next free one, also counting those of the plan before. */
    static EpicPlan withIds(List<Part> parts, EpicPlan before) {
        int next = Stream.concat(parts.stream(), before.parts().stream()).map(Part::id).filter(Objects::nonNull)
                .mapToInt(id -> Integer.parseInt(id.substring("PART-".length()))).max().orElse(0);
        var all = new ArrayList<Part>();
        for (Part p : parts) {
            all.add(p.id() != null ? p : new Part("PART-" + ++next, p.title(), p.repository(), p.fulfils(),
                    p.replaces(), p.after(), p.details(), p.points()));
        }
        return new EpicPlan(List.copyOf(all));
    }

    /** What a program can find out for certain. Empty if the epic can be built this way. */
    public List<String> problems(Epic epic) throws IOException {
        var progress = epic.progress();
        var problems = new ArrayList<String>();
        if (parts.size() > MAX_PARTS) {
            problems.add("The plan has " + parts.size() + " parts. More than " + MAX_PARTS
                    + " is too much for one epic.");
        }
        var points = epic.approved().all().stream().flatMap(r -> r.criteria().stream()).toList();
        var valid = points.stream().map(Criterion::id).toList();
        var ids = new HashSet<String>();
        var fulfilled = new HashSet<String>();
        var replaced = new HashSet<String>();
        for (Part part : parts) {
            String name = part.id() + " (" + part.title() + ")";
            if (!ids.add(part.id())) {
                problems.add("Two parts have the id " + part.id() + ". Remove it from the new one.");
            }
            fulfilled.addAll(part.fulfils());
            var started = progress.of(part.id());
            if (started != null) {
                if (!started.part().equals(part)) {
                    problems.add(name + " was started with another text already. Put it back as it was. To have "
                            + "it changed, comment on its pull request, or add a new part.");
                }
                continue; // Everything else was checked before it began, and may be different by now.
            }
            for (String id : part.after()) {
                if (id.equals(part.id()) || !ids.contains(id)) {
                    problems.add(name + " comes after " + id + ", but there is no such part above it.");
                }
            }
            if (part.title().isBlank()) {
                problems.add(name + " needs a title.");
            }
            if (part.points().isEmpty()) {
                problems.add(name + " needs at least one point that a test can check.");
            }
            if (part.fulfils().isEmpty()) {
                problems.add(name + " does not say which points of the epic it fulfils.");
            }
            for (String id : part.fulfils()) {
                if (!valid.contains(id)) {
                    problems.add(name + " fulfils " + id + ", which is not an approved point of the epic.");
                }
            }
            var repository = epic.repository(part.repository());
            if (repository == null) {
                problems.add(name + " names the repository \"" + part.repository() + "\". It must be one of: "
                        + String.join(", ", epic.repositories().stream().map(Repository::name).toList()) + ".");
                continue;
            }
            if (part.replaces().isEmpty()) {
                continue;
            }
            var there = repository.requirements().all().stream().flatMap(r -> r.criteria().stream())
                    .map(Criterion::id).toList();
            for (String id : part.replaces()) {
                if (!there.contains(id)) {
                    problems.add(name + " replaces " + id + ", which is not in the requirements of "
                            + repository.name() + ".");
                } else if (!replaced.add(repository.name() + " " + id)) {
                    problems.add(name + " replaces " + id + " of " + repository.name() + ", as an earlier part does.");
                }
            }
        }
        progress.all().stream().map(Progress.Entry::part).filter(p -> !ids.contains(p.id())).forEach(p ->
                problems.add(p.id() + " (" + p.title() + ") was started already, so it cannot be left out."));
        points.stream().filter(point -> !fulfilled.contains(point.id())).forEach(point ->
                problems.add("No part fulfils " + point.id() + ": " + point.text()));
        return problems;
    }
}
