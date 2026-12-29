package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import specloop.model.ClaudeModel;
import specloop.model.Message;
import specloop.model.ModelException;
import specloop.model.Pricing;
import specloop.model.Provider;
import specloop.model.Reply;
import specloop.model.ToolCall;
import specloop.model.ToolResult;
import specloop.model.ToolSpec;
import specloop.model.Usage;

/** Checks the translation to and from Claude's format, against a small local web server. */
class ClaudeModelTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final List<ToolSpec> TOOLS = List.of(new ToolSpec("read_file", "Reads.", List.of(
            new ToolSpec.Parameter("path", ToolSpec.Type.STRING, "Where.", true),
            new ToolSpec.Parameter("start_line", ToolSpec.Type.INTEGER, "First.", false))));

    static final String WANTS_TOOL = """
            {"id":"msg_1","type":"message","role":"assistant","model":"m","stop_reason":"tool_use",
             "stop_sequence":null,"content":[
               {"type":"thinking","thinking":"","signature":"sig-123"},
               {"type":"text","text":"Let me look."},
               {"type":"tool_use","id":"toolu_1","name":"read_file","input":{"path":"A.java","start_line":5}}],
             "usage":{"input_tokens":10,"cache_read_input_tokens":20,"cache_creation_input_tokens":30,"output_tokens":40}}""";

    static final String ANSWERS = """
            {"id":"msg_2","type":"message","role":"assistant","model":"m","stop_reason":"end_turn",
             "stop_sequence":null,"content":[{"type":"text","text":"It is an app."}],
             "usage":{"input_tokens":1,"cache_read_input_tokens":0,"cache_creation_input_tokens":0,"output_tokens":2}}""";

    HttpServer server;
    final List<JsonNode> requests = new ArrayList<>();
    final Deque<String> responses = new ArrayDeque<>();
    int status = 200;
    ClaudeModel model;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/messages", exchange -> {
            requests.add(JSON.readTree(exchange.getRequestBody()));
            byte[] body = responses.poll().getBytes();
            exchange.getResponseHeaders().set("content-type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        model = connect(Provider.CLAUDE);
    }

    ClaudeModel connect(Provider provider) {
        return new ClaudeModel(provider, AnthropicOkHttpClient.builder()
                .apiKey("test").maxRetries(0)
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort()).build(),
                provider.defaultModel());
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void translatesAReply() {
        responses.add(WANTS_TOOL);
        Reply reply = model.send("Be brief.", List.of(new Message.User("Hi")), TOOLS);
        assertEquals("Let me look.", reply.text());
        assertEquals(Reply.Stop.TOOLS, reply.stop());
        assertEquals(List.of(new ToolCall("toolu_1", "read_file", Map.of("path", "A.java", "start_line", 5))),
                reply.toolCalls());
        assertEquals(new Usage(10, 20, 30, 40), reply.usage());
    }

    @Test
    void describesToolsAndInstructions() {
        responses.add(ANSWERS);
        model.send("Be brief.", List.of(new Message.User("Hi")), TOOLS);
        JsonNode sent = requests.getFirst();
        assertEquals("claude-opus-5-6", sent.at("/model").asText());
        assertEquals("Be brief.", sent.at("/system").asText());
        assertEquals("Hi", sent.at("/messages/0/content").asText());
        assertEquals("read_file", sent.at("/tools/0/name").asText());
        assertEquals("integer", sent.at("/tools/0/input_schema/properties/start_line/type").asText());
        assertEquals("[\"path\"]", sent.at("/tools/0/input_schema/required").toString());
    }

    @Test
    void sendsEarlierRepliesBackUnchanged() throws Exception {
        responses.add(WANTS_TOOL);
        responses.add(ANSWERS);
        var question = new Message.User("Hi");
        Reply first = model.send("s", List.of(question), TOOLS);
        var result = new Message.ToolResults(List.of(new ToolResult("toolu_1", "off limits", true)));
        Reply second = model.send("s", List.of(question, first, result), TOOLS);

        assertEquals(Reply.Stop.DONE, second.stop());
        JsonNode messages = requests.getLast().at("/messages");
        assertEquals(JSON.readTree(WANTS_TOOL).at("/content"), messages.at("/1/content"));
        assertEquals("tool_result", messages.at("/2/content/0/type").asText());
        assertEquals("toolu_1", messages.at("/2/content/0/tool_use_id").asText());
        assertTrue(messages.at("/2/content/0/is_error").asBoolean());
    }

    @Test
    void explainsARejectedSignIn() {
        status = 401;
        responses.add("""
                {"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}""");
        var e = assertThrows(ModelException.class,
                () -> model.send("s", List.of(new Message.User("Hi")), TOOLS));
        assertEquals("Claude did not accept your sign-in. The README explains how to set it up.",
                e.getMessage());
    }

    /** Other models leave out parts that Claude always sends, such as a signature. */
    @Test
    void worksWithOtherModels() {
        responses.add("""
                {"id":"x","type":"message","role":"assistant","model":"glm","stop_reason":"tool_use",
                 "content":[{"type":"thinking","thinking":"Hmm."},
                   {"type":"tool_use","id":"call_1","name":"read_file","input":{"path":"A.java"}}],
                 "usage":{"input_tokens":10,"output_tokens":40}}""");
        responses.add(ANSWERS);
        var free = connect(Provider.OPENROUTER);
        var question = new Message.User("Hi");
        Reply first = free.send("s", List.of(question), TOOLS);
        assertEquals(new Usage(10, 0, 0, 40), first.usage());
        var result = new Message.ToolResults(List.of(new ToolResult("call_1", "class A {}", false)));
        assertEquals("It is an app.", free.send("s", List.of(question, first, result), TOOLS).text());

        JsonNode sent = requests.getLast();
        assertEquals("z-ai/glm-5.3:free", sent.at("/model").asText());
        assertEquals("Hmm.", sent.at("/messages/1/content/0/thinking").asText());
        assertEquals("call_1", sent.at("/messages/1/content/1/id").asText());
        assertTrue(sent.at("/cache_control").isMissingNode());
        assertEquals("ephemeral", sentByClaude().at("/cache_control/type").asText());
    }

    private JsonNode sentByClaude() {
        responses.add(ANSWERS);
        model.send("s", List.of(new Message.User("Hi")), TOOLS);
        return requests.getLast();
    }

    @Test
    void refusesModelsWhosePriceIsUnknown() {
        assertEquals(0, Provider.OPENROUTER.cost("z-ai/glm-5.3:free", new Usage(9, 9, 9, 9)));
        assertEquals(0, Provider.OLLAMA.cost("gpt-oss:20b", new Usage(9, 9, 9, 9)));
        for (var paid : List.of("z-ai/glm-5.3", "openrouter/free", "openrouter/auto")) {
            assertThrows(IllegalArgumentException.class,
                    () -> Provider.OPENROUTER.cost(paid, Usage.NONE));
        }
        for (var cloud : List.of("glm-4.7:cloud", "gpt-oss:120b-cloud")) {
            assertThrows(IllegalArgumentException.class,
                    () -> Provider.OLLAMA.cost(cloud, Usage.NONE));
        }
        assertThrows(IllegalArgumentException.class,
                () -> Provider.CLAUDE.cost("z-ai/glm-5.3:free", Usage.NONE));
        assertThrows(IllegalArgumentException.class, () -> Provider.OPENROUTER.connect("x:free", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> Provider.GEMINI.connect("x", Map.of()));
    }

    @Test
    void estimatesCost() {
        var million = new Usage(1_000_000, 1_000_000, 1_000_000, 1_000_000);
        assertEquals(29.20, Pricing.cost("claude-opus-5-6", million), 1e-9);
        assertEquals(0.0006, Pricing.cost("claude-haiku-5-5", new Usage(1_000, 0, 0, 1_000)), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> Pricing.cost("unknown", Usage.NONE));
    }
}
