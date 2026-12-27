package specloop.model;

/** The outcome of one {@link ToolCall}. Errors go back to the model too, so that it can adapt. */
public record ToolResult(String callId, String text, boolean isError) {}
