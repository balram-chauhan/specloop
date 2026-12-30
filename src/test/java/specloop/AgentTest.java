package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;
import static specloop.model.ScriptedModel.callTools;
import static specloop.model.ScriptedModel.lastResult;
import static specloop.model.ScriptedModel.reply;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.harness.AgentStoppedException;
import specloop.harness.Limits;
import specloop.harness.Transcript;
import specloop.model.ScriptedModel;
import specloop.tools.PlainText;
import specloop.tools.ToolException;

/** Our rules around Spring AI's loop, driven by a scripted model so that every path is free. */
class AgentTest {

    static final Limits PLENTY = new Limits(10, 100);
    static final String ADA = "{\"name\":\"Ada\"}";

    int greetings;

    class Greeter {
        @Tool(name = "greet", description = "Greets.", resultConverter = PlainText.class)
        public String greet(@ToolParam String name, @ToolParam(required = false) Integer times) {
            if (name == null) throw new ToolException("'name' is required.");
            greetings++;
            return "hello\n\"" + name + "\"";
        }
    }

    /** What the model was sent at each step. */
    final List<List<Message>> seen = new ArrayList<>();

    Agent agent(Limits limits, List<Function<List<Message>, ChatResponse>> steps) {
        return agent(limits, steps, new Transcript());
    }

    Agent agent(Limits limits, List<Function<List<Message>, ChatResponse>> steps, Transcript transcript) {
        List<Function<List<Message>, ChatResponse>> recorded = new ArrayList<>();
        for (var step : steps) {
            recorded.add(conversation -> {
                seen.add(List.copyOf(conversation));
                return step.apply(conversation);
            });
        }
        // Every call costs one dollar.
        return new Agent(new ScriptedModel(recorded), "Be kind.", List.of(new Greeter()), limits,
                usage -> 1, AgentListener.SILENT, transcript);
    }

    @Test
    void answersWithoutTools() {
        // The brackets would break a template.
        assertEquals("42", agent(PLENTY, List.of(c -> answer("42"))).run("What is {x} in <y>?"));
        assertEquals(List.of("Be kind.", "What is {x} in <y>?"),
                seen.getFirst().stream().map(Message::getText).toList());
    }

    @Test
    void runsAToolAndSendsTheWholeConversationBack() {
        var agent = agent(PLENTY, List.of(c -> callTool("greet", ADA), c -> answer("Done")));
        assertEquals("Done", agent.run("Greet Ada"));
        assertEquals(4, seen.getLast().size()); // instructions, task, request for a tool, its result
        assertEquals("hello\n\"Ada\"", lastResult(seen.getLast())); // plain, not JSON
        assertEquals(2, agent.calls());
        assertEquals(2, agent.spent());
    }

    @Test
    void answersEveryToolCallInOneMessage() {
        agent(PLENTY, List.of(
                c -> callTools(new AssistantMessage.ToolCall("a", "function", "greet", ADA),
                        new AssistantMessage.ToolCall("b", "function", "greet", ADA)),
                c -> answer("Done"))).run("Greet twice");
        var results = (ToolResponseMessage) seen.getLast().getLast();
        assertEquals(List.of("a", "b"),
                results.getResponses().stream().map(ToolResponseMessage.ToolResponse::id).toList());
    }

    @Test
    void reportsToolProblemsToTheModelAndCarriesOn() {
        assertEquals("Error: 'name' is required.", resultOf("greet", "{}"));
        assertEquals("Error: There is no tool called delete.", resultOf("delete", "{}"));
        String badArguments = "Error: The tool could not use these arguments. Check their names and types.";
        assertEquals(badArguments, resultOf("greet", "{\"name\":\"Ada\",\"times\":\"many\"}"));
        assertEquals(badArguments, resultOf("greet", "{\"name\":"));
    }

    String resultOf(String tool, String input) {
        assertEquals("Done", agent(PLENTY, List.of(c -> callTool(tool, input), c -> answer("Done"))).run("x"));
        return lastResult(seen.getLast());
    }

    @Test
    void stopsAtTheCallLimit() {
        var agent = agent(new Limits(3, 100), Collections.nCopies(9, c -> callTool("greet", ADA)));
        var e = assertThrows(AgentStoppedException.class, () -> agent.run("Never stop"));
        assertTrue(e.getMessage().contains("all 3 model calls"));
        assertEquals(3, agent.calls());
    }

    @Test
    void stopsAtTheSpendingLimit() {
        var agent = agent(new Limits(100, 2), Collections.nCopies(9, c -> callTool("greet", ADA)));
        var e = assertThrows(AgentStoppedException.class, () -> agent.run("Never stop"));
        assertTrue(e.getMessage().contains("spending limit of $2.00"));
        assertEquals(2, seen.size());
    }

    @Test
    void doesNotStopALongRunBeforeOurOwnLimit() {
        // Spring AI by itself would stop after 40 uses of one tool.
        var steps = new ArrayList<Function<List<Message>, ChatResponse>>(
                Collections.nCopies(60, c -> callTool("greet", ADA)));
        steps.add(c -> answer("Done"));
        assertEquals("Done", agent(new Limits(100, 100), steps).run("x"));
        assertEquals(60, greetings);
    }

    @ParameterizedTest
    @ValueSource(strings = {"max_tokens", "MAX_TOKENS", "refusal", "SAFETY", "MALFORMED_FUNCTION_CALL"})
    void neverRunsToolsFromAReplyThatWasCutShort(String reason) {
        var message = callTool("greet", ADA).getResult().getOutput();
        assertThrows(AgentStoppedException.class,
                () -> agent(PLENTY, List.of(c -> reply(message, reason))).run("x"));
        assertEquals(0, greetings);
    }

    /** Says how long the conversation is by now. */
    static Function<List<Message>, ChatResponse> atTokens(int tokens, ChatResponse reply) {
        return c -> ChatResponse.builder().from(reply)
                .metadata(ChatResponseMetadata.builder().usage(new DefaultUsage(tokens, 0)).build()).build();
    }

    static List<String> texts(List<Message> messages) {
        return messages.stream().map(Message::getText).toList();
    }

    @Test
    void goesOnFromNotesWhenTheConversationIsTooLong() {
        var transcript = new Transcript();
        var agent = agent(new Limits(10, 100, 1000), List.of(
                atTokens(900, callTool("greet", ADA)),
                atTokens(1001, callTool("greet", ADA)),
                c -> answer("NOTES ONE"),
                atTokens(500, callTool("greet", ADA)),
                atTokens(1200, callTool("greet", ADA)),
                c -> answer("NOTES TWO"),
                c -> answer("Done")), transcript);
        assertEquals("Done", agent.run("Greet"));
        assertEquals(7, agent.calls()); // the notes count too
        assertEquals(4, greetings);

        // To write the notes, the model sees everything it said, unchanged, and one request more.
        assertEquals(6 + 1, seen.get(2).size());
        assertEquals(transcript.messages().subList(0, 6), seen.get(2).subList(0, 6));
        // Then only the instructions and the task with the notes.
        assertEquals(2, seen.get(3).size());
        assertTrue(texts(seen.get(3)).getLast().startsWith("Greet"));
        assertTrue(texts(seen.get(3)).getLast().endsWith("NOTES ONE"));
        // New messages follow the notes.
        assertEquals(seen.get(3), seen.get(4).subList(0, 2));
        assertEquals(4, seen.get(4).size());
        // The second notes replace the first.
        assertEquals(2, seen.get(6).size());
        assertFalse(texts(seen.get(6)).getLast().contains("NOTES ONE"));
        // Nothing is lost from the transcript.
        assertEquals(2 + 4 * 2 + 1, transcript.messages().size());
    }

    @Test
    void stopsWhenTheModelWritesNoNotes() {
        var agent = agent(new Limits(10, 100, 1000), List.of(atTokens(2000, callTool("greet", ADA)),
                c -> callTool("greet", ADA), c -> callTool("greet", ADA)));
        var e = assertThrows(AgentStoppedException.class, () -> agent.run("x"));
        assertTrue(e.getMessage().contains("--max-context"));
        assertEquals(1, greetings); // a tool in place of notes does not run
    }

    @Test
    void goesOnWhereItStopped() {
        var transcript = new Transcript();
        assertThrows(AgentStoppedException.class, () -> agent(new Limits(1, 100),
                List.of(c -> callTool("greet", ADA)), transcript).run("Greet"));
        assertEquals("Done", agent(PLENTY, List.of(c -> answer("Done")), transcript).run("ignored"));
        assertEquals(List.of("Be kind.", "Greet"), texts(seen.getLast()).subList(0, 2));
        assertEquals("hello\n\"Ada\"", lastResult(seen.getLast()));
        assertEquals(1, greetings);
        // It has its answer, so running it again costs nothing.
        assertEquals("Done", agent(PLENTY, List.of(), transcript).run("ignored"));
    }

    @Test
    void saysSoWhenToolsWereInterrupted() {
        var transcript = new Transcript();
        transcript.add(new SystemMessage("Be kind."), 0);
        transcript.add(new UserMessage("Greet"), 0);
        transcript.add(callTool("greet", ADA).getResult().getOutput(), 0);
        assertEquals("Done", agent(PLENTY, List.of(c -> answer("Done")), transcript).run("ignored"));
        assertTrue(lastResult(seen.getLast()).contains("interrupted"));
        assertEquals(0, greetings);
    }

    @Test
    void reportsAModelThatCannotBeUsedAsAStop() {
        var e = assertThrows(AgentStoppedException.class, () -> agent(PLENTY, List.of(c -> {
            throw new IllegalStateException("outer", new IllegalStateException("no network"));
        })).run("x"));
        assertEquals("The model could not be used: no network", e.getMessage());
    }
}
