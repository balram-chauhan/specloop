package specloop.harness;

import java.util.Comparator;
import java.util.List;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import specloop.model.ModelProblem;

/**
 * One agent working on one task. The loop from stage 1 is now inside Spring AI's {@link
 * ToolCallingAdvisor}. What stays ours is what we would not leave to a framework: the limits, in
 * {@link Guard}, what the model remembers, in {@link Memory}, and what a tool may do, in the tools
 * themselves.
 */
public final class Agent {

    static final String INTERRUPTED = "The program was interrupted here. This may have happened, "
            + "partly happened or not happened at all. Check before you go on.";

    private final Guard guard;
    private final Transcript transcript;
    private final String instructions;
    private final ChatClient client;

    /**
     * @param instructions the agent's role, sent with every call
     * @param tools objects with {@code @Tool} methods. This is all the agent can do
     * @param pricing the cost of one call in dollars
     * @param transcript where the conversation is kept. If it already holds one, the agent goes on
     *     from there
     */
    public Agent(ChatModel model, String instructions, List<?> tools, Limits limits,
            ToDoubleFunction<Usage> pricing, AgentListener listener, Transcript transcript) {
        this.transcript = transcript;
        this.guard = new Guard(limits, pricing, listener);
        this.instructions = instructions;

        List<ToolCallback> watched = Stream.of(ToolCallbacks.from(tools.toArray()))
                .<ToolCallback>map(tool -> new WatchedTool(tool, listener))
                // Java lists methods in any order it likes. A continued run should send the same tools in
                // the same order, or the provider cannot reuse what it has cached.
                .sorted(Comparator.comparing(tool -> tool.getToolDefinition().name()))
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
                .defaultAdvisors(loop, new Memory(transcript, limits.maxContext(), listener), guard)
                .defaultToolCallbacks(watched)
                .build();
    }

    /**
     * Works on a task until there is an answer. If the transcript holds an earlier conversation, that
     * one is continued and the task given here is not used.
     *
     * @throws AgentStoppedException if a limit is reached or the model cannot go on
     */
    public String run(String task) {
        if (transcript.messages().isEmpty()) {
            transcript.add(new SystemMessage(instructions), 0);
            transcript.add(new UserMessage(task), 0);
        }
        if (transcript.messages().getLast() instanceof AssistantMessage last) {
            if (!last.hasToolCalls()) {
                return text(last.getText()); // It had answered already.
            }
            // It was waiting for tools. Every request needs a reply, and an honest one.
            transcript.add(ToolResponseMessage.builder().responses(last.getToolCalls().stream()
                    .map(call -> new ToolResponseMessage.ToolResponse(call.id(), call.name(), INTERRUPTED))
                    .toList()).build(), 0);
        }
        return converse();
    }

    /**
     * Works on a task until a result was handed in with the given tool.
     *
     * @throws AgentStoppedException also if it does not hand in anything
     */
    public String run(String task, String tool) {
        String answer = run(task);
        if (!hasUsed(tool)) {
            // Some models describe the result and forget to hand it in.
            answer = reply("Nothing was handed in. Do that now, with the " + tool + " tool.");
        }
        if (!hasUsed(tool)) {
            throw new AgentStoppedException("It did not hand in any result. Its last words were: " + answer);
        }
        return answer;
    }

    /** Says one thing more, after an answer, and works on until there is a new one. */
    private String reply(String message) {
        transcript.add(new UserMessage(message), 0);
        return converse();
    }

    /** Whether a tool was used without a problem, also before the run was continued. */
    private boolean hasUsed(String tool) {
        return transcript.messages().stream()
                .flatMap(m -> m instanceof ToolResponseMessage results
                        ? results.getResponses().stream() : Stream.empty())
                .anyMatch(r -> r.name().equals(tool) && !r.responseData().startsWith(WatchedTool.ERROR)
                        && !r.responseData().equals(INTERRUPTED));
    }

    private String converse() {
        try {
            // Passed as messages, because .user(task) would treat { and } in the text as a template.
            return text(client.prompt()
                    .messages(List.<Message>copyOf(transcript.messages()))
                    .call()
                    .content());
        } catch (AgentStoppedException e) {
            throw e;
        } catch (RuntimeException e) {
            // Tools never get here, because their failures are told to the model.
            throw new AgentStoppedException(ModelProblem.explain(e), e);
        }
    }

    private static String text(String answer) {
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
