package specloop.requirements;

import java.util.ArrayList;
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
     * One more requirement, with ids for its points.
     *
     * @param replaced ids of points that no longer hold
     */
    public Requirements with(List<String> newTechnology, String title, List<String> points, List<String> replaced) {
        var proposed = new ArrayList<Requirement>();
        for (Requirement r : all) {
            var kept = r.criteria().stream().filter(c -> !replaced.contains(c.id())).toList();
            if (!kept.isEmpty()) {
                proposed.add(new Requirement(r.id(), r.title(), r.description(), kept));
            }
        }
        proposed.add(new Requirement(null, title, "", points.stream().map(p -> new Criterion(null, p)).toList()));
        return Ids.settle(this, newTechnology, proposed);
    }

    /** Null if there is none with this id. */
    public Requirement find(String id) {
        return all.stream().filter(r -> r.id() != null && r.id().equals(id)).findFirst().orElse(null);
    }
}
