package specloop.cli;

import java.io.PrintStream;
import specloop.harness.AgentListener;

/** Prints each step of the loop, and with {@code trace} also what the model gets to read. */
record Progress(PrintStream out, boolean trace) implements AgentListener {

    private static final int MAX_INPUT = 200;

    @Override
    public void onReply(int call, long read, long cached, long written, double spent, String text) {
        out.printf("%n[model call %d] read %,d tokens (%,d from cache), wrote %,d, $%.4f so far%n",
                call, read, cached, written, spent);
        if (!text.isBlank()) {
            out.println("  says: " + text.strip());
        }
    }

    @Override
    public void onNotes(long tokensBefore, String notes) {
        out.printf("%n[notes] The conversation had %,d tokens, so the agent goes on from its own notes.%n",
                tokensBefore);
        if (trace) {
            out.println(notes.indent(8).stripTrailing());
        }
    }

    @Override
    public void onToolResult(String tool, String input, String result, boolean failed) {
        boolean shorten = !trace && input.length() > MAX_INPUT;
        out.printf("  tool: %s %s%n", tool, shorten ? input.substring(0, MAX_INPUT) + "..." : input);
        if (trace || failed) {
            out.println(result.stripTrailing().indent(8).stripTrailing());
        } else {
            out.printf("        returned %,d lines%n", result.lines().count());
        }
    }
}
