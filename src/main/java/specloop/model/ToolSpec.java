package specloop.model;

import java.util.List;

/** What the model is told about a tool. The description is how it decides when to use it. */
public record ToolSpec(String name, String description, List<Parameter> parameters) {

    public enum Type { STRING, INTEGER }

    public record Parameter(String name, Type type, String description, boolean required) {}
}
