package specloop.cli;

import java.io.IOException;
import java.io.UncheckedIOException;
import specloop.model.ModelProblem;

/** Says in one line what went wrong, where a stack trace would help only the people who built this. */
final class Problems {

    private Problems() {}

    static String explain(Exception e) {
        return switch (e) {
            case IllegalArgumentException ours -> ours.getMessage(); // Written for the person.
            case IOException io -> "A file could not be used: " + io.getMessage();
            case UncheckedIOException io -> io.getMessage() + ": " + io.getCause().getMessage();
            default -> ModelProblem.explain(e);
        };
    }
}
