package specloop.requirements;

import java.util.List;

/**
 * One thing the product can do, from the user's point of view.
 *
 * @param id such as REQ-001, or null while it has none
 */
public record Requirement(String id, String title, String description, List<Criterion> criteria) {}
