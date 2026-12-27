package specloop.model;

/** The model could not be reached, or rejected the request. */
public class ModelException extends RuntimeException {

    public ModelException(String message, Throwable cause) {
        super(message, cause);
    }
}
