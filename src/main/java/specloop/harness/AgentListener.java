package specloop.harness;

/** Hears about every step of the loop, so that it can be shown or saved. */
public interface AgentListener {

    /** @param spent the cost of the whole run so far, in dollars */
    void onReply(int call, long tokensRead, long tokensCached, long tokensWritten, double spent, String text);

    void onToolResult(String tool, String input, String result, boolean failed);

    AgentListener SILENT = new AgentListener() {
        @Override
        public void onReply(int call, long read, long cached, long written, double spent, String text) {}

        @Override
        public void onToolResult(String tool, String input, String result, boolean failed) {}
    };
}
