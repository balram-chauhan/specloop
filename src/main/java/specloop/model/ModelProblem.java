package specloop.model;

/** Says in a line or two why a model could not be used. */
public final class ModelProblem {

    private static final int MAX_LENGTH = 500;

    private ModelProblem() {}

    public static String explain(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (isDailyLimit(cause)) {
            return "The daily limit of this model is used up. Go on tomorrow, when it starts again.";
        }
        String message = cause.getMessage() == null ? cause.toString() : cause.getMessage();
        // Google adds a long technical list to its messages.
        message = message.split("\nDetails:", 2)[0].strip();
        if (message.length() > MAX_LENGTH) {
            message = message.substring(0, MAX_LENGTH) + "...";
        }
        return "The model could not be used: " + message;
    }

    /** Google names the limit that was reached, such as GenerateRequestsPerDayPerProjectPerModel. */
    static boolean isDailyLimit(Throwable e) {
        return e.getMessage() != null && e.getMessage().contains("PerDay");
    }
}
