package specloop.harness;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import specloop.tools.ToolException;

/**
 * Wraps a tool to report each use, and to turn every failure into a message for the model. The model
 * can then try another way, where an exception would end the run.
 */
record WatchedTool(ToolCallback tool, AgentListener listener) implements ToolCallback {

    static final String ERROR = "Error: ";

    @Override
    public ToolDefinition getToolDefinition() {
        return tool.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return tool.getToolMetadata();
    }

    @Override
    public String call(String input) {
        return call(input, null);
    }

    @Override
    public String call(String input, ToolContext context) {
        String result;
        boolean failed = false;
        try {
            result = tool.call(input);
        } catch (RuntimeException e) {
            result = ERROR + explain(e);
            failed = true;
        }
        listener.onToolResult(getToolDefinition().name(), input, result, failed);
        return result;
    }

    private static String explain(RuntimeException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ToolException) {
                return cause.getMessage();
            }
        }
        // Spring AI could not match the arguments to the tool.
        return "The tool could not use these arguments. Check their names and types.";
    }

    /** Models sometimes ask for a tool that does not exist. Tell them so. */
    static ToolCallback missing(String name) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder().name(name).description("missing").inputSchema("{}").build();
            }

            @Override
            public String call(String input) {
                throw new ToolException("There is no tool called " + name + ".");
            }
        };
    }
}
