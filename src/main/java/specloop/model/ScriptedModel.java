package specloop.model;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A stand-in that plays back prepared replies. It is free, instant and always the same, which makes
 * it ideal for testing the harness. It says nothing about how well a real model would do.
 */
public final class ScriptedModel implements Model {

    /** A step can look at the conversation so far, to react to what a tool returned. */
    private final Deque<Function<List<Message>, Reply>> steps;

    public ScriptedModel(List<Function<List<Message>, Reply>> steps) {
        this.steps = new ArrayDeque<>(steps);
    }

    @Override
    public Reply send(String instructions, List<Message> conversation, List<ToolSpec> tools) {
        if (steps.isEmpty()) {
            throw new IllegalStateException("The script is over, but the agent asked for more.");
        }
        return steps.poll().apply(conversation);
    }

    public static Reply answer(String text) {
        return new Reply(text, List.of(), Reply.Stop.DONE, Usage.NONE, null);
    }

    public static Reply callTool(String name, Map<String, Object> input) {
        var call = new ToolCall("call-" + name, name, input);
        return new Reply("", List.of(call), Reply.Stop.TOOLS, Usage.NONE, null);
    }

    /** A short run that works on any folder: list the files, read the first one, then answer. */
    public static ScriptedModel demo() {
        return new ScriptedModel(List.of(
                conversation -> callTool("list_files", Map.of()),
                conversation -> callTool("read_file", Map.of("path", firstLine(conversation))),
                conversation -> answer("""
                        This is the stand-in, not a real model, so it cannot answer your question. \
                        It listed the files and read %s, which is how a real run begins.\
                        """.formatted(firstLine(conversation.subList(0, 3))))));
    }

    private static String firstLine(List<Message> conversation) {
        var results = (Message.ToolResults) conversation.getLast();
        return results.results().getFirst().text().lines().findFirst().orElse("");
    }
}
