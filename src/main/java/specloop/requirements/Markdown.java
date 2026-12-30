package specloop.requirements;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Requirements as a file that people can read and edit. Anything it cannot place is an error with a
 * line number, because dropping it would quietly lose something a person wrote.
 */
public final class Markdown {

    private static final String TITLE = "# Requirements";
    private static final String TECHNOLOGY = "Technology";
    private static final String ASSUMPTIONS = "Assumptions";
    private static final String QUESTIONS = "Questions";
    private static final String REMOVED = "Removed";

    private static final String DRAFT_NOTE =
            "<!-- A draft. Change anything you like. New headings and points get their ids later. -->";
    private static final String APPROVED_NOTE =
            "<!-- Approved. To change it, use: specloop requirements -->";

    private static final Pattern REQUIREMENT_HEADING = Pattern.compile("(?:(" + Ids.REQUIREMENT.pattern()
            + ")\\s*:\\s*)?(.*)");
    private static final Pattern POINT = Pattern.compile("\\**(?:(" + Ids.CRITERION.pattern()
            + ")\\**\\s*:\\**\\s*)?(.*)");

    private Markdown() {}

    public static String write(Draft draft) {
        var out = new StringBuilder(TITLE).append("\n\n").append(DRAFT_NOTE).append("\n");
        writeList(TECHNOLOGY, draft.requirements().technology(), out);
        write(draft.requirements().all(), out);
        writeList(QUESTIONS, draft.questions(), out);
        writeList(ASSUMPTIONS, draft.assumptions(), out);
        return out.toString();
    }

    public static String write(Requirements approved) {
        var out = new StringBuilder(TITLE).append("\n\n").append(APPROVED_NOTE).append("\n");
        writeList(TECHNOLOGY, approved.technology(), out);
        write(approved.all(), out);
        writeList(REMOVED, approved.removed().stream().map(c -> c.id() + ": " + c.text()).toList(), out);
        return out.toString();
    }

    private static void write(List<Requirement> requirements, StringBuilder out) {
        for (var r : requirements) {
            out.append("\n## ").append(r.id()).append(": ").append(r.title()).append("\n");
            if (!r.description().isEmpty()) {
                out.append("\n").append(r.description()).append("\n");
            }
            if (!r.criteria().isEmpty()) {
                out.append("\n");
            }
            r.criteria().forEach(c -> out.append("- ").append(c.id()).append(": ").append(c.text()).append("\n"));
        }
    }

    private static void writeList(String heading, List<String> points, StringBuilder out) {
        if (!points.isEmpty()) {
            out.append("\n## ").append(heading).append("\n\n");
            points.forEach(point -> out.append("- ").append(point).append("\n"));
        }
    }

    /** One part of the file: a heading, the text under it, and the list after that. */
    private static final class Section {
        final String heading;
        final StringBuilder text = new StringBuilder();
        final List<StringBuilder> points = new ArrayList<>();

        Section(String heading) {
            this.heading = heading;
        }

        List<String> pointTexts() {
            return points.stream().map(p -> oneLine(p.toString())).filter(p -> !p.isEmpty()).toList();
        }
    }

    /**
     * @throws IllegalArgumentException if there is something in the file that does not belong there
     */
    public static Draft read(String file, String name) {
        var technology = new ArrayList<String>();
        var requirements = new ArrayList<Requirement>();
        var removed = new ArrayList<Criterion>();
        var assumptions = new ArrayList<String>();
        var questions = new ArrayList<String>();
        for (Section section : sections(file, name)) {
            switch (section.heading) {
                case TECHNOLOGY -> technology.addAll(section.pointTexts());
                case ASSUMPTIONS -> assumptions.addAll(section.pointTexts());
                case QUESTIONS -> questions.addAll(section.pointTexts());
                case REMOVED -> section.pointTexts().forEach(p -> removed.add(criterion(p)));
                default -> requirements.add(requirement(section));
            }
        }
        for (var c : removed) {
            if (c.id() == null) {
                throw new IllegalArgumentException(name + ": a point under Removed has no id: " + c.text());
            }
        }
        return new Draft(new Requirements(List.copyOf(technology), List.copyOf(requirements), List.copyOf(removed)),
                List.copyOf(assumptions), List.copyOf(questions));
    }

    private static List<Section> sections(String file, String name) {
        var sections = new ArrayList<Section>();
        Section current = null;
        boolean gap = false; // an empty line since the last text
        int number = 0;
        for (String line : file.lines().toList()) {
            number++;
            String content = line.strip();
            if (content.isEmpty()) {
                gap = true;
                continue;
            }
            if (content.equals(TITLE) || (content.startsWith("<!--") && content.endsWith("-->"))) {
                continue;
            }
            if (content.startsWith("## ")) {
                current = new Section(content.substring(3).strip());
                sections.add(current);
            } else if (current == null || content.startsWith("#")) {
                throw new IllegalArgumentException(name + ", line " + number + ": \"" + content
                        + "\" does not belong to a requirement. Each requirement starts with \"## \" and a title.");
            } else if (content.startsWith("- ") || content.startsWith("* ")) {
                current.points.add(new StringBuilder(content.substring(2)));
            } else if (current.points.isEmpty()) {
                current.text.append(current.text.isEmpty() ? "" : gap ? "\n\n" : " ").append(content);
            } else if (Character.isWhitespace(line.charAt(0)) || !gap) {
                current.points.getLast().append(' ').append(content);
            } else {
                throw new IllegalArgumentException(name + ", line " + number + ": put \"" + content
                        + "\" above the list, or start the line with \"- \" to make it a point.");
            }
            gap = false;
        }
        return sections;
    }

    private static Requirement requirement(Section section) {
        var heading = REQUIREMENT_HEADING.matcher(section.heading);
        heading.matches();
        return new Requirement(heading.group(1), oneLine(heading.group(3)), section.text.toString(),
                section.pointTexts().stream().map(Markdown::criterion).filter(c -> !c.text().isEmpty()).toList());
    }

    /** With the id in front, if there is one. Agents like to repeat it. */
    static Criterion criterion(String point) {
        var matcher = POINT.matcher(oneLine(point));
        matcher.matches();
        return matcher.group(1) == null
                ? new Criterion(null, oneLine(point))
                : new Criterion(matcher.group(1), oneLine(matcher.group(4)));
    }

    static String oneLine(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").strip();
    }
}
