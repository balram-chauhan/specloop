package specloop.model;

/** Who runs the model. */
public enum Provider {
    CLAUDE("claude-opus-5-6", 100_000),
    GEMINI("gemini-3.5-flash-lite", 100_000),
    OPENROUTER("z-ai/glm-5.3:free", 100_000),
    /** Its usual context is far smaller, and it forgets the start without saying so. */
    OLLAMA("gpt-oss:20b", 24_000);

    private final String defaultModel;
    private final long defaultContext;

    Provider(String defaultModel, long defaultContext) {
        this.defaultModel = defaultModel;
        this.defaultContext = defaultContext;
    }

    public String defaultModel() {
        return defaultModel;
    }

    /** How long, in tokens, a conversation may become before the agent goes on from notes. */
    public long defaultContext() {
        return defaultContext;
    }
}
