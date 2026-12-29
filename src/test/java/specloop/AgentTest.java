package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.harness.AgentStoppedException;
import specloop.harness.Limits;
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
        List<Function<List<Message>, ChatResponse>> recorded = new ArrayList<>();
        for (var step : steps) {
            recorded.add(conversation -> {
                seen.add(List.copyOf(conversation));
                return step.apply(conversation);
            });
        }
        // Every call costs one dollar.
        return new Agent(new ScriptedModel(recorded), "Be kind.", List.of(new Greeter()), limits,
                usage -> 1, AgentListener.SILENT);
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
}
