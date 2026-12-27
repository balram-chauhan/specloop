package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.harness.AgentStoppedException;
import specloop.harness.Limits;
import specloop.model.Message;
import specloop.model.Reply;
import specloop.model.ScriptedModel;
import specloop.model.ToolCall;
import specloop.model.ToolResult;
import specloop.model.ToolSpec;
import specloop.model.Usage;
import specloop.tools.Tool;
import specloop.tools.ToolException;
import specloop.tools.ToolInput;

/** The loop, driven by a scripted model so that every path can be checked for free. */
class AgentTest {

    /** Says hello, unless asked to greet nobody. */
    static final Tool GREET = new Tool() {
        @Override
        public ToolSpec spec() {
            return new ToolSpec("greet", "Greets.", List.of());
        }

        @Override
        public String run(ToolInput input) throws ToolException {
            return "hello " + input.text("name");
        }
    };

    static final AgentListener QUIET = new AgentListener() {
        @Override
        public void onReply(int call, Reply reply, double spent) {}

        @Override
        public void onToolResult(ToolCall call, ToolResult result) {}
    };

    /** What the model was sent at each step. */
    final List<List<Message>> seen = new ArrayList<>();

    @SafeVarargs
    final Agent agent(Limits limits, Function<List<Message>, Reply>... steps) {
        List<Function<List<Message>, Reply>> recorded = new ArrayList<>();
        for (var step : steps) {
            recorded.add(conversation -> {
                seen.add(conversation);
                return step.apply(conversation);
            });
        }
        // Every call costs one dollar.
        return new Agent(new ScriptedModel(recorded), "Be kind.", List.of(GREET), limits,
                usage -> 1, QUIET);
    }

    static final Limits PLENTY = new Limits(10, 100);

    ToolResult lastResult() {
        return ((Message.ToolResults) seen.getLast().getLast()).results().getLast();
    }

    @Test
    void answersWithoutTools() {
        assertEquals("42", agent(PLENTY, c -> answer("42")).run("What is the answer?"));
        assertEquals(List.of(new Message.User("What is the answer?")), seen.getFirst());
    }

    @Test
    void runsAToolAndSendsTheWholeConversationBack() {
        var result = agent(PLENTY, c -> callTool("greet", Map.of("name", "Ada")), c -> answer("Done"))
                .run("Greet Ada");
        assertEquals("Done", result);
        assertEquals(3, seen.getLast().size()); // the task, the request for a tool, its result
        assertEquals(new ToolResult("call-greet", "hello Ada", false), lastResult());
    }

    @Test
    void answersEveryToolCallInOneMessage() {
        var two = new Reply("", List.of(
                new ToolCall("a", "greet", Map.of("name", "Ada")),
                new ToolCall("b", "greet", Map.of("name", "Bob"))), Reply.Stop.TOOLS, Usage.NONE, null);
        agent(PLENTY, c -> two, c -> answer("Done")).run("Greet both");
        var results = (Message.ToolResults) seen.getLast().getLast();
        assertEquals(List.of("a", "b"), results.results().stream().map(ToolResult::callId).toList());
    }

    @Test
    void reportsToolProblemsToTheModelAndCarriesOn() {
        assertEquals("Done", agent(PLENTY, c -> callTool("greet", Map.of()), c -> answer("Done")).run("x"));
        assertEquals(new ToolResult("call-greet", "'name' is required and must be text.", true), lastResult());

        assertEquals("Done", agent(PLENTY, c -> callTool("delete", Map.of()), c -> answer("Done")).run("x"));
        assertEquals("There is no tool called delete.", lastResult().text());
    }

    @Test
    void stopsAtTheCallLimit() {
        Function<List<Message>, Reply> again = c -> callTool("greet", Map.of("name", "Ada"));
        var agent = agent(new Limits(3, 100), Collections.nCopies(9, again).toArray(Function[]::new));
        var e = assertThrows(AgentStoppedException.class, () -> agent.run("Never stop"));
        assertTrue(e.getMessage().contains("all 3 model calls"));
        assertEquals(3, seen.size());
    }

    @Test
    void stopsAtTheSpendingLimit() {
        Function<List<Message>, Reply> again = c -> callTool("greet", Map.of("name", "Ada"));
        var agent = agent(new Limits(100, 2), Collections.nCopies(9, again).toArray(Function[]::new));
        var e = assertThrows(AgentStoppedException.class, () -> agent.run("Never stop"));
        assertTrue(e.getMessage().contains("spending limit of $2.00"));
        assertEquals(2, seen.size());
    }

    @ParameterizedTest
    @EnumSource(value = Reply.Stop.class, names = {"TOO_LONG", "REFUSED", "OTHER"})
    void neverRunsToolsFromAReplyThatWasCutShort(Reply.Stop stop) {
        var cut = new Reply("", callTool("greet", Map.of("name", "Ada")).toolCalls(), stop, Usage.NONE, null);
        assertThrows(AgentStoppedException.class, () -> agent(PLENTY, c -> cut).run("x"));
        assertEquals(1, seen.size());
    }
}
