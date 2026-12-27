package specloop.model;

import java.util.Map;

/**
 * The model's request to run a tool. It is only a request: nothing happens until the harness acts
 * on it.
 *
 * @param id chosen by the model's provider, and repeated in the {@link ToolResult}
 */
public record ToolCall(String id, String name, Map<String, Object> input) {}
