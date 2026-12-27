package specloop.cli;

import java.io.PrintStream;
import specloop.harness.AgentListener;
import specloop.model.Reply;
import specloop.model.ToolCall;
import specloop.model.ToolResult;

/** Prints each step of the loop, and with {@code trace} also what the model gets to read. */
record Progress(PrintStream out, boolean trace) implements AgentListener {

    @Override
    public void onReply(int call, Reply reply, double spent) {
        var usage = reply.usage();
        out.printf("%n[model call %d] read %,d tokens (%,d from cache), wrote %,d, $%.4f so far%n",
                call, usage.totalInput(), usage.cacheRead(), usage.output(), spent);
        if (reply.stop() == Reply.Stop.TOOLS && !reply.text().isBlank()) {
            out.println("  says: " + reply.text());
        }
    }

    @Override
    public void onToolResult(ToolCall call, ToolResult result) {
        out.printf("  tool: %s %s%n", call.name(), call.input());
        if (trace || result.isError()) {
            out.println(result.text().stripTrailing().indent(8).stripTrailing());
        } else {
            out.printf("        returned %,d lines%n", result.text().lines().count());
        }
    }
}
