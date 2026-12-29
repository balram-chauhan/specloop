package specloop.harness;

import java.util.function.ToDoubleFunction;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.metadata.FinishReasonCategory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;

/**
 * Stands between Spring AI's loop and the model, and sees every single call. Spring AI can limit how
 * many tools run, but knows nothing about money, so the limits are enforced here.
 */
final class Guard implements CallAdvisor {

    private final Limits limits;
    private final ToDoubleFunction<Usage> pricing;
    private final AgentListener listener;

    private int calls;
    private double spent;

    Guard(Limits limits, ToDoubleFunction<Usage> pricing, AgentListener listener) {
        this.limits = limits;
        this.pricing = pricing;
        this.listener = listener;
    }

    /** A higher number is closer to the model. This puts the guard inside the loop, not around it. */
    @Override
    public int getOrder() {
        return ToolCallingAdvisor.DEFAULT_ORDER + 100;
    }

    @Override
    public String getName() {
        return "guard";
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        if (calls == limits.maxCalls()) {
            throw new AgentStoppedException(
                    "It used all " + limits.maxCalls() + " model calls without finishing.");
        }
        if (spent >= limits.maxDollars()) {
            throw new AgentStoppedException(
                    "It reached the spending limit of $%.2f.".formatted(limits.maxDollars()));
        }
        var response = chain.nextCall(request);
        record(response.chatResponse());
        checkFinished(response.chatResponse());
        return response;
    }

    private void record(ChatResponse reply) {
        calls++;
        if (reply == null) {
            return;
        }
        Usage usage = reply.getMetadata().getUsage();
        spent += pricing.applyAsDouble(usage);
        Long cached = usage.getCacheReadInputTokens();
        String text = reply.getResult() == null ? "" : reply.getResult().getOutput().getText();
        listener.onReply(calls, usage.getPromptTokens(), cached == null ? 0 : cached,
                usage.getTotalTokens() - usage.getPromptTokens(), spent,
                reply.hasToolCalls() && text != null ? text : "");
    }

    /** A reply that was cut short can hold half a tool request, so stop before any tool runs. */
    private static void checkFinished(ChatResponse reply) {
        var reason = reply == null || reply.getResult() == null
                ? FinishReasonCategory.OTHER
                : reply.getResult().getMetadata().getFinishReasonCategory();
        switch (reason) {
            case COMPLETED, TOOL_CALL -> {}
            case TRUNCATED -> throw new AgentStoppedException("Its reply was too long.");
            case FILTERED -> throw new AgentStoppedException("The model declined to continue.");
            default -> throw new AgentStoppedException("The model stopped unexpectedly.");
        }
    }

    int calls() {
        return calls;
    }

    double spent() {
        return spent;
    }
}
