package specloop.model;

/** Who runs the model. */
public enum Provider {
    CLAUDE("claude-opus-5-6"),
    GEMINI("gemini-3.5-flash-lite"),
    OPENROUTER("z-ai/glm-5.3:free"),
    OLLAMA("gpt-oss:20b");

    private final String defaultModel;

    Provider(String defaultModel) {
        this.defaultModel = defaultModel;
    }

    public String defaultModel() {
        return defaultModel;
    }
}
