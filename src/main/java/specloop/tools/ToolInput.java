package specloop.tools;

import java.util.Map;

/** The values the model sent with a tool call. A model can get these wrong, so each is checked. */
public record ToolInput(Map<String, Object> values) {

    public String text(String name) throws ToolException {
        if (values.get(name) instanceof String text && !text.isBlank()) {
            return text;
        }
        throw new ToolException("'" + name + "' is required and must be text.");
    }

    public String text(String name, String fallback) throws ToolException {
        return values.get(name) == null ? fallback : text(name);
    }

    public int number(String name, int fallback) throws ToolException {
        return switch (values.get(name)) {
            case null -> fallback;
            case Integer number -> number;
            default -> throw new ToolException("'" + name + "' must be a whole number.");
        };
    }
}
