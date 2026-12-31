package specloop.requirements;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Everything the product should do.
 *
 * @param technology what to build it with, such as the language. Empty if nobody has said
 * @param removed criteria that were approved once and no longer apply. They are kept so that their
 *     ids are never used for something else
 */
public record Requirements(List<String> technology, List<Requirement> all, List<Criterion> removed) {

    public static final Requirements NONE = new Requirements(List.of(), List.of(), List.of());

    /**
     * An id for a new requirement.
     *
     * @param taken ids that are used elsewhere, in work that is not merged yet
     */
    public String freeId(List<String> taken) {
        int highest = Math.max(Ids.highestRequirement(this), taken.stream().mapToInt(Ids::number).max().orElse(0));
        return "REQ-%03d".formatted(highest + 1);
    }

    /**
     * One more requirement, which keeps the ids that it has.
     *
     * @param replaced ids of points that no longer hold
     */
    public Requirements with(List<String> newTechnology, Requirement added, List<String> replaced) {
        if (find(added.id()) != null || removed.stream().anyMatch(c -> c.id().startsWith(added.id() + "."))) {
            throw new IllegalArgumentException("Somebody else used " + added.id() + " in the meantime. Give one of the "
                    + "two another id by hand, also in the tests.");
        }
        var changed = new ArrayList<Requirement>();
        var gone = new ArrayList<>(removed);
        for (Requirement r : all) {
            var kept = r.criteria().stream().filter(c -> !replaced.contains(c.id())).toList();
            r.criteria().stream().filter(c -> replaced.contains(c.id())).forEach(gone::add);
            if (!kept.isEmpty()) {
                changed.add(new Requirement(r.id(), r.title(), r.description(), kept));
            }
        }
        changed.add(added);
        changed.sort(Comparator.comparingInt(r -> Ids.number(r.id())));
        return new Requirements(newTechnology, List.copyOf(changed), List.copyOf(gone));
    }

    /** Null if there is none with this id. */
    public Requirement find(String id) {
        return all.stream().filter(r -> r.id() != null && r.id().equals(id)).findFirst().orElse(null);
    }
}
