package specloop.tools;

/** The model writes the arguments, and can leave out one that is required. */
final class Arguments {

    private Arguments() {}

    static String required(String name, String value) {
        if (value == null || value.isEmpty()) {
            throw new ToolException("'" + name + "' is required.");
        }
        return value;
    }
}
