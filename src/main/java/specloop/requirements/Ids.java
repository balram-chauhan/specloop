package specloop.requirements;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Gives every requirement and criterion its id. Plain code does this, not the agent.
 *
 * <p>An approved id is permanent. A criterion that is reworded gets a new one, because it now asks for
 * something else, and the tests for the old words prove nothing about the new. An id that was never
 * approved can still change.
 */
final class Ids {

    static final Pattern REQUIREMENT = Pattern.compile("REQ-(\\d{3,9})");
    static final Pattern CRITERION = Pattern.compile("(REQ-\\d{3,9})\\.(\\d{1,9})");

    private Ids() {}

    /** The proposal with every id filled in, and with everything it takes away listed as removed. */
    static Requirements settle(Requirements approved, List<String> technology, List<Requirement> proposed) {
        int highest = highestRequirement(approved);
        var ids = new String[proposed.size()];
        Set<String> used = new HashSet<>();
        for (int i = 0; i < ids.length; i++) {
            String id = proposed.get(i).id();
            if (id != null && (approved.find(id) != null || number(id) > highest) && used.add(id)) {
                ids[i] = id;
            }
        }
        int next = highest;
        var settled = new ArrayList<Requirement>();
        for (int i = 0; i < ids.length; i++) {
            while (ids[i] == null) {
                String free = "REQ-%03d".formatted(++next);
                ids[i] = used.add(free) ? free : null;
            }
            Requirement r = proposed.get(i);
            settled.add(new Requirement(ids[i], r.title(), r.description(),
                    settle(ids[i], r.criteria(), approved)));
        }

        var removed = new ArrayList<>(approved.removed());
        var kept = new HashSet<String>();
        settled.forEach(r -> r.criteria().forEach(c -> kept.add(c.id())));
        approved.all().forEach(r -> r.criteria().stream()
                .filter(c -> !kept.contains(c.id())).forEach(removed::add));
        return new Requirements(technology, List.copyOf(settled), List.copyOf(removed));
    }

    private static List<Criterion> settle(String requirement, List<Criterion> proposed, Requirements approved) {
        Requirement before = approved.find(requirement);
        List<Criterion> old = before == null ? List.of() : before.criteria();
        int highest = Stream.concat(old.stream(), approved.removed().stream())
                .filter(c -> c.id().startsWith(requirement + "."))
                .mapToInt(c -> numberInRequirement(c.id())).max().orElse(0);

        // First those that keep an id, so that no new one takes it.
        var unique = proposed.stream().map(Criterion::text).distinct().toList();
        var ids = new String[unique.size()];
        Set<String> used = new HashSet<>();
        for (int i = 0; i < ids.length; i++) {
            String text = unique.get(i);
            String same = old.stream().filter(c -> c.text().equals(text)).map(Criterion::id).findFirst().orElse(null);
            String given = proposed.stream().filter(c -> c.text().equals(text)).findFirst().orElseThrow().id();
            boolean neverApproved = given != null && given.startsWith(requirement + ".")
                    && numberInRequirement(given) > highest;
            String id = same != null ? same : neverApproved ? given : null;
            if (id != null && used.add(id)) {
                ids[i] = id;
            }
        }
        int next = highest;
        var settled = new ArrayList<Criterion>();
        for (int i = 0; i < ids.length; i++) {
            while (ids[i] == null) {
                String free = requirement + "." + ++next;
                ids[i] = used.add(free) ? free : null;
            }
            settled.add(new Criterion(ids[i], unique.get(i)));
        }
        return List.copyOf(settled);
    }

    private static int highestRequirement(Requirements approved) {
        return Stream.concat(approved.all().stream().map(Requirement::id),
                        approved.removed().stream().map(c -> c.id().substring(0, c.id().indexOf('.'))))
                .mapToInt(Ids::number).max().orElse(0);
    }

    private static int number(String requirement) {
        return Integer.parseInt(requirement.substring("REQ-".length()));
    }

    private static int numberInRequirement(String criterion) {
        return Integer.parseInt(criterion.substring(criterion.indexOf('.') + 1));
    }
}
