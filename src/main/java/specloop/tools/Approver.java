package specloop.tools;

/** Asks the person before something that cannot be undone, or that runs code nobody has read. */
@FunctionalInterface
public interface Approver {

    boolean allows(String question);
}
