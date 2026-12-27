package specloop.model;

import java.util.List;

/**
 * What the model sent back.
 *
 * @param text what it said, possibly empty
 * @param toolCalls the tools it wants us to run, possibly none
 * @param stop why it stopped writing
 * @param usage what the call used
 * @param original the provider's own form of this reply, or null. A provider can need its replies
 *     back exactly as it sent them (Claude does, for its hidden reasoning), so we keep it and never
 *     look inside.
 */
public record Reply(String text, List<ToolCall> toolCalls, Stop stop, Usage usage, Object original)
        implements Message {

    public enum Stop {
        /** It finished its answer. */
        DONE,
        /** It is waiting for us to run tools. */
        TOOLS,
        /** It reached the length limit, so the reply is cut off. */
        TOO_LONG,
        /** It declined to continue. */
        REFUSED,
        /** Something this program does not handle. */
        OTHER
    }
}
