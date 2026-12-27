package specloop.harness;

import specloop.model.Reply;
import specloop.model.ToolCall;
import specloop.model.ToolResult;

/** Watches an agent work. The loop reports what happens and does not care who is listening. */
public interface AgentListener {

    /** @param spent dollars used by the whole run so far */
    void onReply(int call, Reply reply, double spent);

    void onToolResult(ToolCall call, ToolResult result);
}
