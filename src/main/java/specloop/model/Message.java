package specloop.model;

import java.util.List;

/** One entry in the conversation. An agent's memory is nothing more than a list of these. */
public sealed interface Message permits Message.User, Reply, Message.ToolResults {

    /** Something the person said. */
    record User(String text) implements Message {}

    /** What the tools returned, one result for every tool the model asked for. */
    record ToolResults(List<ToolResult> results) implements Message {}
}
