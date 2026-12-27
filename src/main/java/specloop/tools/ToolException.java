package specloop.tools;

/** A tool could not do what was asked. The model reads the message, so it should help it recover. */
public class ToolException extends Exception {

    public ToolException(String message) {
        super(message);
    }
}
