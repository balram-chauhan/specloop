package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import specloop.model.GeminiModel;
import specloop.model.Message;
import specloop.model.ModelException;
import specloop.model.Reply;
import specloop.model.ToolResult;
import specloop.model.Usage;

/** Checks the translation to and from Gemini's format, against a small local web server. */
class GeminiModelTest {

    static final ObjectMapper JSON = new ObjectMapper();

    /** Two tool requests at once. Only the first is signed, and only the first has an id. */
    static final String WANTS_TOOLS = """
            {"candidates":[{"finishReason":"STOP","content":{"role":"model","parts":[
               {"text":"Thinking it over","thought":true},
               {"text":"Let me look."},
               {"functionCall":{"id":"g1","name":"read_file","args":{"path":"A.java","start_line":5}},"thoughtSignature":"sig-1"},
               {"functionCall":{"name":"list_files","args":{}}}]}}],
             "usageMetadata":{"promptTokenCount":30,"cachedContentTokenCount":20,"candidatesTokenCount":5,"thoughtsTokenCount":7}}""";

    static final String ANSWERS = """
            {"candidates":[{"finishReason":"STOP","content":{"role":"model","parts":[{"text":"It is "},{"text":"an app."}]}}]}""";

    record Canned(int status, String body) {}

    HttpServer server;
    final List<JsonNode> requests = new ArrayList<>();
    final List<String> addresses = new ArrayList<>();
    final Deque<Canned> responses = new ArrayDeque<>();
    GeminiModel model;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(JSON.readTree(exchange.getRequestBody()));
            addresses.add(exchange.getRequestURI() + " "
                    + exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            var canned = responses.poll();
            byte[] body = canned.body().getBytes();
            exchange.sendResponseHeaders(canned.status(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        model = new GeminiModel("http://127.0.0.1:" + server.getAddress().getPort(), "key",
                "gemini-3.5-flash-lite", Duration.ZERO);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    Reply send(Message... conversation) {
        return model.send("Be brief.", List.of(conversation), ClaudeModelTest.TOOLS);
    }

    @Test
    void translatesAReply() {
        responses.add(new Canned(200, WANTS_TOOLS));
        Reply reply = send(new Message.User("Hi"));
        assertEquals("Let me look.", reply.text());
        assertEquals(Reply.Stop.TOOLS, reply.stop());
        assertEquals(new Usage(10, 20, 0, 12), reply.usage());
        assertEquals(Map.of("path", "A.java", "start_line", 5), reply.toolCalls().get(0).input());
        assertEquals("list_files", reply.toolCalls().get(1).name());
    }

    @Test
    void describesToolsAndInstructions() {
        responses.add(new Canned(200, ANSWERS));
        assertEquals("It is an app.", send(new Message.User("Hi")).text());
        assertEquals("/models/gemini-3.5-flash-lite:generateContent key", addresses.getFirst());
        JsonNode sent = requests.getFirst();
        assertEquals("Be brief.", sent.at("/systemInstruction/parts/0/text").asText());
        assertEquals("Hi", sent.at("/contents/0/parts/0/text").asText());
        JsonNode tool = sent.at("/tools/0/functionDeclarations/0");
        assertEquals("read_file", tool.at("/name").asText());
        assertEquals("integer", tool.at("/parametersJsonSchema/properties/start_line/type").asText());
        assertEquals("[\"path\"]", tool.at("/parametersJsonSchema/required").toString());
    }

    @Test
    void sendsEarlierRepliesBackUnchangedAndAnswersEveryCall() throws Exception {
        responses.add(new Canned(200, WANTS_TOOLS));
        responses.add(new Canned(200, ANSWERS));
        var question = new Message.User("Hi");
        Reply first = send(question);
        var results = new Message.ToolResults(List.of(
                new ToolResult(first.toolCalls().get(0).id(), "off limits", true),
                new ToolResult(first.toolCalls().get(1).id(), "A.java", false)));
        assertEquals(Reply.Stop.DONE, send(question, first, results).stop());

        JsonNode contents = requests.getLast().at("/contents");
        assertEquals(JSON.readTree(WANTS_TOOLS).at("/candidates/0/content"), contents.get(1));
        assertEquals(JSON.readTree("""
                {"role":"user","parts":[
                  {"functionResponse":{"name":"read_file","id":"g1","response":{"error":"off limits"}}},
                  {"functionResponse":{"name":"list_files","response":{"output":"A.java"}}}]}"""),
                contents.get(2));
    }

    @ParameterizedTest
    @CsvSource({"MAX_TOKENS,TOO_LONG", "SAFETY,REFUSED", "MALFORMED_FUNCTION_CALL,OTHER"})
    void recognisesRepliesThatWereCutShort(String reason, Reply.Stop expected) {
        responses.add(new Canned(200, WANTS_TOOLS.replace("STOP", reason)));
        assertEquals(expected, send(new Message.User("Hi")).stop());
    }

    @Test
    void recognisesABlockedQuestion() {
        responses.add(new Canned(200, "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}"));
        assertEquals(Reply.Stop.REFUSED, send(new Message.User("Hi")).stop());
    }

    @Test
    void triesAgainWhenGoogleIsOverloaded() {
        responses.add(new Canned(503, "busy"));
        responses.add(new Canned(200, ANSWERS));
        assertEquals("It is an app.", send(new Message.User("Hi")).text());

        for (int i = 0; i < 3; i++) responses.add(new Canned(503, "busy"));
        assertError("Gemini returned error 503.");
        assertEquals(5, requests.size());
    }

    @Test
    void explainsErrorsWithoutTryingAgain() {
        responses.add(new Canned(400, "{\"error\":{\"message\":\"API key not valid.\"}}"));
        assertError("Gemini returned error 400: API key not valid.");
        responses.add(new Canned(429, "{\"error\":{\"message\":\"Quota exceeded.\"}}"));
        assertError("Gemini says you reached a limit of your plan: Quota exceeded.");
        assertEquals(2, requests.size());
    }

    void assertError(String expected) {
        var e = assertThrows(ModelException.class, () -> send(new Message.User("Hi")));
        assertTrue(e.getMessage().equals(expected), e.getMessage());
    }
}
