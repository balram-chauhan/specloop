package specloop.requirements;

/**
 * One thing that must be true, and that a test can check.
 *
 * @param id such as REQ-001.2, or null while it has none
 * @param text on one line
 */
public record Criterion(String id, String text) {}
