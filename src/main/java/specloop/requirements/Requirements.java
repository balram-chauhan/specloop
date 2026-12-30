package specloop.requirements;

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

    /** Null if there is none with this id. */
    public Requirement find(String id) {
        return all.stream().filter(r -> r.id() != null && r.id().equals(id)).findFirst().orElse(null);
    }
}
