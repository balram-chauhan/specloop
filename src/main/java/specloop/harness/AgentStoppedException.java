package specloop.harness;

/** The agent ended without an answer. */
public class AgentStoppedException extends RuntimeException {

    public AgentStoppedException(String message) {
        super(message);
    }
}
