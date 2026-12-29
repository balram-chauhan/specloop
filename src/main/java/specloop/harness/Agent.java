package specloop.harness;

import java.util.List;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;

/**
 * One agent working on one task. The loop from stage 1 is now inside Spring AI's {@link
 * ToolCallingAdvisor}. What stays ours is what we would not leave to a framework: the limits, in
 * {@link Guard}, and what a tool may do, in the tools themselves.
 */
public final class Agent {

    private final Guard guard;
    private final String instructions;
    private final ChatClient client;

    /**
     * @param instructions the agent's role, sent with every call
     * @param tools objects with {@code @Tool} methods. This is all the agent can do
     * @param pricing the cost of one call in dollars
     */
    public Agent(ChatModel model, String instructions, List<?> tools, Limits limits,
            ToDoubleFunction<Usage> pricing, AgentListener listener) {
        this.guard = new Guard(limits, pricing, listener);
        this.instructions = instructions;

        List<ToolCallback> watched = Stream.of(ToolCallbacks.from(tools.toArray()))
                .<ToolCallback>map(tool -> new WatchedTool(tool, listener))
                .toList();
        var loop = ToolCallingAdvisor.builder()
                .toolCallingManager(ToolCallingManager.builder()
                        .toolCallbackResolver(name -> new WatchedTool(WatchedTool.missing(name), listener))
                        .resolutionFallbackEnabled(true)
                        // The guard already limits the run.
                        .unlimitedCallsPerTool()
                        .unlimitedTotalToolCalls()
                        .build())
                .build();
        this.client = ChatClient.builder(model)
                .defaultAdvisors(loop, guard)
                .defaultToolCallbacks(watched)
                .build();
    }

    /**
     * Works on a task until there is an answer.
     *
     * @throws AgentStoppedException if a limit is reached or the model cannot go on
     */
    public String run(String task) {
        // Passed as messages, because .user(task) would treat { and } in the text as a template.
        String answer = client.prompt()
                .messages(new SystemMessage(instructions), new UserMessage(task))
                .call()
                .content();
        return answer == null ? "" : answer;
    }

    /** Model calls so far, also when the run was stopped. */
    public int calls() {
        return guard.calls();
    }

    /** Dollars spent so far, also when the run was stopped. */
    public double spent() {
        return guard.spent();
    }
}
