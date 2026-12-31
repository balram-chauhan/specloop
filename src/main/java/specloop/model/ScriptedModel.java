package specloop.model;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

/**
 * A stand-in that plays back prepared replies. It is free, instant and always the same, which makes
 * it ideal for testing the harness. It says nothing about how well a real model would do.
 */
public final class ScriptedModel implements ChatModel {

    /** A step can look at the conversation so far, to react to what a tool returned. */
    private final Deque<Function<List<Message>, ChatResponse>> steps;

    public ScriptedModel(List<Function<List<Message>, ChatResponse>> steps) {
        this.steps = new ArrayDeque<>(steps);
    }

    /** For continuing a run: leaves out the steps that were already played. */
    public ScriptedModel skip(long played) {
        for (long i = 0; i < played; i++) {
            steps.poll();
        }
        return this;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        if (steps.isEmpty()) {
            throw new IllegalStateException("The script is over, but the agent asked for more.");
        }
        return steps.poll().apply(prompt.getInstructions());
    }

    /** Options that can carry tools, as those of every real model here can. */
    @Override
    public ChatOptions getOptions() {
        return ToolCallingChatOptions.builder().build();
    }

    public static ChatResponse answer(String text) {
        return reply(new AssistantMessage(text), "stop");
    }

    public static ChatResponse callTool(String name, String arguments) {
        return callTools(new AssistantMessage.ToolCall("call-" + name, "function", name, arguments));
    }

    public static ChatResponse callTools(AssistantMessage.ToolCall... calls) {
        return reply(AssistantMessage.builder().content("").toolCalls(List.of(calls)).build(), "tool_calls");
    }

    public static ChatResponse reply(AssistantMessage message, String finishReason) {
        return new ChatResponse(List.of(new Generation(message,
                ChatGenerationMetadata.builder().finishReason(finishReason).build())));
    }

    /** What the last tool returned. */
    public static String lastResult(List<Message> conversation) {
        return ((ToolResponseMessage) conversation.getLast()).getResponses().getLast().responseData();
    }

    /** A short run that works on any folder: list the files, read the first one, then answer. */
    public static ScriptedModel askDemo() {
        return new ScriptedModel(List.of(
                conversation -> callTool("list_files", "{}"),
                conversation -> callTool("read_file", "{\"path\":\"%s\"}"
                        .formatted(lastResult(conversation).lines().findFirst().orElse(""))),
                conversation -> answer("""
                        This is the stand-in, not a real model, so it cannot answer your question. It \
                        listed the files and read the first one, which is how a real run begins.""")));
    }

    /** Writes one fixed requirement, whatever was asked, or one question if it may only check. */
    public static ScriptedModel requirementsDemo(boolean check) {
        return new ScriptedModel(List.of(
                conversation -> check
                        ? callTool("save_questions", """
                                {"questions":["This is where the analyst would ask about gaps."],"assumptions":[]}""")
                        : callTool("save_requirements", """
                                {"requirements":[{"title":"Say hello","description":"A demo by the stand-in.",\
                                "criteria":["Entering Ada shows: Hello, Ada!","An empty name shows an error."]}],\
                                "assumptions":["Names can have spaces."],"questions":["Which programming language and framework do you want?"]}"""),
                conversation -> answer("""
                        This is the stand-in, not a real model, so it ignored your words. It shows the steps \
                        of a real run.""")));
    }

    /**
     * A whole build: a plan, a test file that names every id, a finding, a fix, and a second review.
     * It only fits a change that is too small for the security reviewer.
     */
    public static ScriptedModel buildDemo() {
        return new ScriptedModel(List.of(
                conversation -> callTool("save_plan", """
                        {"approach":"One file, as this is only a demo.","tasks":[{"title":"Add the demo",\
                        "details":"Add a test file.","points":[%s]}]}""".formatted(ids(conversation, "\"", ","))),
                conversation -> answer("Planned."),
                conversation -> callTool("write_file", """
                        {"path":"specloop-demo-test.md","content":"Not a real test. It names: %s\\n"}"""
                        .formatted(ids(conversation, "", " "))),
                conversation -> callTool("run_tests", "{}"),
                conversation -> answer("Added the demo file."),
                conversation -> callTool("report_findings", """
                        {"findings":[{"file":"specloop-demo-test.md","line":1,"problem":"This is no real test.",\
                        "example":"The code does nothing, and it still passes.","mustFix":true}]}"""),
                conversation -> answer("One problem."),
                conversation -> callTool("report_findings", "{\"findings\":[]}"),
                conversation -> answer("No problems."),
                conversation -> callTool("report_verdicts", """
                        {"verdicts":[{"number":1,"verdict":"CONFIRMED","reason":"I read the file."}]}"""),
                conversation -> answer("Confirmed."),
                conversation -> callTool("write_file", """
                        {"path":"specloop-demo-test.md","content":"Still a demo, now fixed. It names: %s\\n"}"""
                        .formatted(ids(conversation, "", " "))),
                conversation -> answer("Fixed it. This is the stand-in, not a real model, so nothing was built."),
                conversation -> callTool("report_findings", "{\"findings\":[]}"),
                conversation -> answer("No problems."),
                conversation -> callTool("report_findings", "{\"findings\":[]}"),
                conversation -> answer("No problems.")));
    }

    /** One part for each repository, all for the same points. */
    public static ScriptedModel planDemo() {
        return new ScriptedModel(List.of(
                conversation -> callTool("save_plan", "{\"parts\":[%s]}".formatted(
                        Pattern.compile("(?m)^- ([^.\\s]\\S*?)(?: \\(still empty\\))?(?:\\. What .*)?$")
                                .matcher(conversation.get(1).getText().replaceFirst("(?s)<requirements>.*", ""))
                                .results().map(repository -> """
                                        {"title":"Demo in %1$s","repository":"%1$s","fulfils":[%2$s],\
                                        "details":"Written by the stand-in.","points":["%1$s has a demo."]}"""
                                        .formatted(repository.group(1), ids(conversation, "\"", ",")))
                                .collect(Collectors.joining(",")))),
                conversation -> answer("""
                        This is the stand-in, not a real model, so this is no real plan. It has one part for each \
                        repository.""")));
    }

    /** The ids of all points that are in force, from the requirements in the task. */
    private static String ids(List<Message> conversation, String quote, String between) {
        String task = conversation.get(1).getText();
        return Pattern.compile("(?m)^- (REQ-\\d+\\.\\d+): ").matcher(task.replaceFirst("(?s)\n## Removed.*", ""))
                .results().map(id -> quote + id.group(1) + quote).collect(Collectors.joining(between));
    }

    /** Adds one file and runs the tests, whatever the task says. */
    public static ScriptedModel changeDemo() {
        return new ScriptedModel(List.of(
                conversation -> callTool("list_files", "{}"),
                conversation -> callTool("write_file",
                        "{\"path\":\"SPECLOOP-DEMO.md\",\"content\":\"Written by the stand-in.\\n\"}"),
                conversation -> callTool("run_tests", "{}"),
                conversation -> answer("""
                        This is the stand-in, not a real model, so it ignored the task. It added \
                        SPECLOOP-DEMO.md and ran the tests, to show the steps of a real run.""")));
    }
}
