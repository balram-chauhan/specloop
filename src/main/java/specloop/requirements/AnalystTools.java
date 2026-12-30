package specloop.requirements;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import specloop.tools.PlainText;
import specloop.tools.ToolException;

/**
 * How the analyst hands in its work. Its answer has to be data, not prose, and a tool gives us that:
 * the arguments have a fixed form, we check them, and the model hears at once what was wrong.
 */
public final class AnalystTools {

    static final String TECHNOLOGY_QUESTION =
            "Which programming language should this be built in, and with which framework, if any?";

    private AnalystTools() {}

    /** A requirement as the model writes it. It never makes up an id. */
    public record Proposed(
            @ToolParam(required = false, description = "The id of the requirement to change, such as REQ-001. "
                    + "Leave it out for a new one.")
            String id,
            @ToolParam(description = "A few words.") String title,
            @ToolParam(description = "One or two sentences.") String description,
            @ToolParam(description = "The full list of points that a test can check. Repeat points that stay "
                    + "the same word for word.")
            List<String> criteria) {}

    /** For writing: it can change everything in the draft. */
    public static final class Writing {

        private final Store store;

        public Writing(Store store) {
            this.store = store;
        }

        @Tool(name = "save_requirements", resultConverter = PlainText.class, description = """
                Saves your work in the draft and shows the result. Give only the requirements that you add \
                or change. All others stay as they are.""")
        public String save(
                @ToolParam(description = "The requirements to add or change.") List<Proposed> requirements,
                @ToolParam(required = false, description = "Ids of requirements to remove completely.")
                List<String> remove,
                @ToolParam(required = false, description = "What to build it with, such as the language and the "
                        + "framework, if the person said so. Replaces the earlier list. Leave it out to keep that.")
                List<String> technology,
                @ToolParam(description = "What you decided yourself because the request left it open. "
                        + "Replaces the earlier list.")
                List<String> assumptions,
                @ToolParam(description = "What only the person can decide. Replaces the earlier list.")
                List<String> questions) {
            var draft = read(store);
            var all = new ArrayList<>(draft.requirements().all());
            for (String id : orEmpty(remove)) {
                all.remove(existing(draft, id));
            }
            for (Proposed p : orEmpty(requirements)) {
                Requirement old = p.id() == null || p.id().isBlank() ? null : existing(draft, p.id().strip());
                var changed = new Requirement(old == null ? null : old.id(), title(p), text(p.description()),
                        criteria(p, old));
                if (old == null) {
                    for (var other : all) {
                        if (other.title().equalsIgnoreCase(changed.title())) {
                            throw new ToolException("There is already a requirement called \"" + other.title()
                                    + "\". To change it, give its id" + (other.id() == null ? "" : ", " + other.id())
                                    + ".");
                        }
                    }
                    all.add(changed);
                } else if (all.contains(old)) {
                    all.set(all.indexOf(old), changed);
                } else {
                    throw new ToolException(old.id() + " is both changed and removed, or changed twice.");
                }
            }
            var chosen = technology == null ? draft.requirements().technology() : texts(technology);
            write(store, new Draft(Ids.settle(store.approved(), chosen, all), texts(assumptions),
                    withTechnology(texts(questions), chosen, store)));
            return "Saved. The draft is now:\n\n" + Markdown.write(read(store));
        }

        private static Requirement existing(Draft draft, String id) {
            Requirement found = draft.requirements().find(id);
            if (found == null) {
                throw new ToolException("There is no requirement " + id + ". Leave out the id to add a new one.");
            }
            return found;
        }

        private static String title(Proposed p) {
            // The id would otherwise be in the heading twice.
            String title = text(p.title()).replaceFirst("^" + Ids.REQUIREMENT.pattern() + "\\s*:\\s*", "");
            if (title.isEmpty()) {
                throw new ToolException("Every requirement needs a title.");
            }
            return title;
        }

        private static List<Criterion> criteria(Proposed p, Requirement old) {
            List<Criterion> criteria = orEmpty(p.criteria()).stream().map(Markdown::criterion)
                    .filter(c -> !c.text().isEmpty()).toList();
            if (criteria.isEmpty()) {
                throw new ToolException("\"" + p.title() + "\" needs at least one point that a test can check.");
            }
            // A point that stays the same keeps its id, whether or not the model repeated it.
            return criteria.stream().map(c -> old == null ? new Criterion(null, c.text()) : old.criteria().stream()
                    .filter(o -> o.text().equals(c.text())).findFirst().orElse(new Criterion(null, c.text())))
                    .toList();
        }
    }

    /** For checking: it can write down questions, but has no way to touch the person's own words. */
    public static final class Checking {

        private final Store store;

        public Checking(Store store) {
            this.store = store;
        }

        @Tool(name = "save_questions", resultConverter = PlainText.class,
                description = "Saves the questions and assumptions that go with the draft.")
        public String save(
                @ToolParam(description = "Gaps, conflicts and points that a test could not check. Name the ids. "
                        + "Replaces the earlier list.")
                List<String> questions,
                @ToolParam(description = "Assumptions that still hold. Replaces the earlier list.")
                List<String> assumptions) {
            var requirements = read(store).requirements();
            write(store, new Draft(requirements, texts(assumptions),
                    withTechnology(texts(questions), requirements.technology(), store)));
            return "Saved.";
        }
    }

    /** The person can edit the file at any time, so it may not be readable just now. */
    private static Draft read(Store store) {
        try {
            return store.draft();
        } catch (IOException | IllegalArgumentException e) {
            throw new ToolException("The draft could not be read: " + e.getMessage());
        }
    }

    private static void write(Store store, Draft draft) {
        try {
            store.save(draft);
        } catch (IOException e) {
            throw new ToolException("The draft could not be saved: " + e.getMessage());
        }
    }

    /** The analyst is told to ask this. If it forgets, the person should still get the question. */
    private static List<String> withTechnology(List<String> questions, List<String> chosen, Store store) {
        if (!chosen.isEmpty() || !store.isNewProject()
                || questions.stream().anyMatch(q -> q.toLowerCase().contains("language"))) {
            return questions;
        }
        return Stream.concat(Stream.of(TECHNOLOGY_QUESTION), questions.stream()).toList();
    }

    private static List<String> texts(List<String> points) {
        return orEmpty(points).stream().map(AnalystTools::text).filter(p -> !p.isEmpty()).toList();
    }

    /** On one line, and without signs that would mean something at the start of a line in the file. */
    private static String text(String text) {
        return Markdown.oneLine(text).replaceFirst("^(?:[-*#]+\\s+|<!--)+", "");
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
