package specloop.harness;

/** Hears about every step of the loop, so that it can be shown or saved. */
public interface AgentListener {

    /** @param spent the cost of the whole run so far, in dollars */
    void onReply(int call, long tokensRead, long tokensCached, long tokensWritten, double spent, String text);

    void onToolResult(String tool, String input, String result, boolean failed);

    /** The conversation became too long, and goes on from these notes. */
    default void onNotes(long tokensBefore, String notes) {}

    static AgentListener both(AgentListener one, AgentListener two) {
        return new AgentListener() {
            @Override
            public void onReply(int call, long read, long cached, long written, double spent, String text) {
                one.onReply(call, read, cached, written, spent, text);
                two.onReply(call, read, cached, written, spent, text);
            }

            @Override
            public void onToolResult(String tool, String input, String result, boolean failed) {
                one.onToolResult(tool, input, result, failed);
                two.onToolResult(tool, input, result, failed);
            }

            @Override
            public void onNotes(long tokensBefore, String notes) {
                one.onNotes(tokensBefore, notes);
                two.onNotes(tokensBefore, notes);
            }
        };
    }

    AgentListener SILENT = new AgentListener() {
        @Override
        public void onReply(int call, long read, long cached, long written, double spent, String text) {}

        @Override
        public void onToolResult(String tool, String input, String result, boolean failed) {}
    };
}
