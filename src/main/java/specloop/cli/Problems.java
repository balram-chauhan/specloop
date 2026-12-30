package specloop.cli;

/** Says in one line what went wrong, where a stack trace would help only the people who built this. */
final class Problems {

    private Problems() {}

    static String explain(RuntimeException e) {
        if (e instanceof IllegalArgumentException) {
            return e.getMessage(); // Ours, written for the person.
        }
        Throwable cause = e;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return "The model could not be used: "
                + (cause.getMessage() == null ? cause.toString() : cause.getMessage());
    }
}
