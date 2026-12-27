package specloop.harness;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import specloop.model.Message;
import specloop.model.Model;
import specloop.model.Reply;
import specloop.model.ToolCall;
import specloop.model.ToolResult;
import specloop.model.ToolSpec;
import specloop.model.Usage;
import specloop.tools.Tool;
import specloop.tools.ToolException;
import specloop.tools.ToolInput;

/**
 * The agent loop: ask the model, run the tools it wants, tell it what happened, and repeat until it
 * has an answer. Everything else in this project supports the {@link #run} method.
 */
public final class Agent {

    private final Model model;
    private final String instructions;
    private final Map<String, Tool> tools;
    private final List<ToolSpec> toolSpecs;
    private final Limits limits;
    private final ToDoubleFunction<Usage> pricing;
    private final AgentListener listener;

    /**
     * @param instructions the agent's role, sent with every call
     * @param tools all it can do. A tool that is not in this list does not exist for the agent
     * @param pricing the cost of one call in dollars
     */
    public Agent(Model model, String instructions, List<Tool> tools, Limits limits,
            ToDoubleFunction<Usage> pricing, AgentListener listener) {
        this.model = model;
        this.instructions = instructions;
        this.tools = tools.stream()
                .collect(Collectors.toMap(tool -> tool.spec().name(), Function.identity()));
        this.toolSpecs = tools.stream().map(Tool::spec).toList();
        this.limits = limits;
        this.pricing = pricing;
        this.listener = listener;
    }

    /**
     * Works on a task until there is an answer.
     *
     * @throws AgentStoppedException if a limit is reached or the model cannot go on
     */
    public String run(String task) {
        List<Message> conversation = new ArrayList<>();
        conversation.add(new Message.User(task));
        double spent = 0;

        for (int call = 1; call <= limits.maxCalls(); call++) {
            Reply reply = model.send(instructions, List.copyOf(conversation), toolSpecs);
            spent += pricing.applyAsDouble(reply.usage());
            listener.onReply(call, reply, spent);

            switch (reply.stop()) {
                case DONE -> {
                    return reply.text();
                }
                case TOOLS -> {
                    if (spent >= limits.maxDollars()) {
                        throw new AgentStoppedException(
                                "It reached the spending limit of $%.2f.".formatted(limits.maxDollars()));
                    }
                    conversation.add(reply);
                    conversation.add(new Message.ToolResults(
                            reply.toolCalls().stream().map(this::runTool).toList()));
                }
                case TOO_LONG -> throw new AgentStoppedException("Its reply was too long.");
                case REFUSED -> throw new AgentStoppedException("The model declined to continue.");
                case OTHER -> throw new AgentStoppedException("The model stopped unexpectedly.");
            }
        }
        throw new AgentStoppedException(
                "It used all " + limits.maxCalls() + " model calls without finishing.");
    }

    /** Runs one tool. A failure becomes a result as well, so that the model can try another way. */
    private ToolResult runTool(ToolCall call) {
        ToolResult result;
        Tool tool = tools.get(call.name());
        if (tool == null) {
            result = new ToolResult(call.id(), "There is no tool called " + call.name() + ".", true);
        } else {
            try {
                String output = tool.run(new ToolInput(call.input()));
                result = new ToolResult(call.id(), output, false);
            } catch (ToolException e) {
                result = new ToolResult(call.id(), e.getMessage(), true);
            }
        }
        listener.onToolResult(call, result);
        return result;
    }
}
