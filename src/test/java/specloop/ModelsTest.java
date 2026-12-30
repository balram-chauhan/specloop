package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.mock.env.MockEnvironment;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.harness.AgentStoppedException;
import specloop.harness.Limits;
import specloop.harness.Transcript;
import specloop.model.Models;
import specloop.model.Pricing;
import specloop.model.Provider;
import specloop.requirements.AnalystTools;
import specloop.model.Wire;
import specloop.runs.Runs;
import specloop.runs.Start;
import specloop.tools.PlainText;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Whole runs against a small local web server that plays the provider. They check what Spring AI
 * really sends, above all that a model gets its own earlier replies back unchanged.
 */
class ModelsTest {

    static final JsonMapper JSON = new JsonMapper();

    record Canned(int status, String body) {}

    static class Clock {
        @Tool(name = "clock", description = "Tells the time.", resultConverter = PlainText.class)
        public String clock() {
            return "ten\no'clock";
        }

        @Tool(name = "alarm", description = "Rings.", resultConverter = PlainText.class)
        public String alarm() {
            return "ring";
        }

        @Tool(name = "stopwatch", description = "Measures.", resultConverter = PlainText.class)
        public String stopwatch() {
            return "0";
        }
    }

    Wire wire;
    HttpServer server;
    final List<JsonNode> requests = new ArrayList<>();
    final List<String> headers = new ArrayList<>();
    final Deque<Canned> responses = new ArrayDeque<>();
    final MockEnvironment settings = new MockEnvironment();

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(JSON.readTree(exchange.getRequestBody().readAllBytes()));
            headers.add(exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("Authorization")
                    + " " + exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            var canned = responses.poll();
            byte[] body = canned.body().getBytes();
            exchange.getResponseHeaders().set("content-type", "application/json");
            exchange.sendResponseHeaders(canned.status(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        settings.withProperty("specloop.gemini.url", url)
                .withProperty("specloop.openrouter.url", url)
                .withProperty("specloop.retry-millis", "1")
                .withProperty("GEMINI_API_KEY", "g-key")
                .withProperty("OPENROUTER_API_KEY", "o-key");
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    Agent agent(Provider provider) {
        return agent(provider, new Transcript());
    }

    Agent agent(Provider provider, Transcript transcript) {
        String name = provider.defaultModel();
        return new Agent(new Models(settings).connect(provider, name, wire), "Be brief.", List.of(new Clock()),
                new Limits(5, 1, 2_000_000), usage -> Pricing.cost(Provider.GEMINI, "gemini-3.5-flash-lite", usage),
                AgentListener.SILENT, transcript);
    }

    static final String GEMINI_TOOL = """
            {"candidates":[{"finishReason":"STOP","content":{"role":"model","parts":[
               {"functionCall":{"id":"g1","name":"clock","args":{}},"thoughtSignature":"c2lnLTE="},
               {"functionCall":{"id":"g2","name":"clock","args":{}}}]}}],
             "usageMetadata":{"promptTokenCount":1000000,"cachedContentTokenCount":500000,
               "candidatesTokenCount":10000,"thoughtsTokenCount":90000,"totalTokenCount":1100000}}""";
    static final String GEMINI_ANSWER = """
            {"candidates":[{"finishReason":"STOP","content":{"role":"model","parts":[{"text":"It is ten."}]}}]}""";

    @Test
    void geminiGetsItsSignedToolRequestsBack() throws Exception {
        responses.add(new Canned(200, GEMINI_TOOL));
        responses.add(new Canned(200, GEMINI_ANSWER));
        var agent = agent(Provider.GEMINI);
        assertEquals("It is ten.", agent.run("What time is it?"));

        assertTrue(headers.getFirst().contains("/models/gemini-3.5-flash-lite:generateContent"));
        assertTrue(headers.getFirst().endsWith("g-key"));
        JsonNode contents = requests.getLast().at("/contents");
        JsonNode sentBack = contents.get(1).at("/parts");
        assertEquals("clock", sentBack.at("/0/functionCall/name").asString());
        assertEquals("c2lnLTE=", sentBack.at("/0/thoughtSignature").asString());
        assertTrue(sentBack.at("/1/thoughtSignature").isMissingNode());
        assertEquals("ten\no'clock", contents.get(2).at("/parts/0/functionResponse/response/result").asString());
        // Spring AI leaves out the ids of the results, so Gemini has to match them by their order.
        assertEquals(2, contents.get(2).at("/parts").size());
        assertEquals(List.of("alarm", "clock", "stopwatch"), requests.getFirst()
                .at("/tools/0/functionDeclarations").valueStream().map(t -> t.at("/name").asString()).toList());
        assertEquals(1.0, requests.getFirst().at("/generationConfig/temperature").asDouble());
        // Half the prompt from cache, and hidden reasoning counted as output.
        assertEquals(0.5 * 0.30 + 0.5 * 0.03 + 0.1 * 2.50, agent.spent(), 1e-9);
    }

    /** The analyst's answer is a list of records, so the model must be told what is inside them. */
    @ParameterizedTest
    @EnumSource(names = {"GEMINI", "OPENROUTER"})
    void describesNestedArguments(Provider provider) {
        responses.add(new Canned(200, provider == Provider.GEMINI ? GEMINI_ANSWER
                : claude("end_turn", "[{\"type\":\"text\",\"text\":\"x\"}]")));
        new Agent(new Models(settings).connect(provider, provider.defaultModel(), null), "x",
                List.of(new AnalystTools.Writing(null)), new Limits(5, 1), usage -> 0, AgentListener.SILENT,
                new Transcript()).run("x");
        JsonNode requirement = requests.getFirst().findValue("criteria");
        assertTrue(requirement.at("/description").asString().contains("word for word"));
        assertEquals("string", requirement.at("/items/type").asString().toLowerCase());
    }

    @Test
    void waitsAndTriesAgainWhenGeminiIsBusy() {
        responses.add(new Canned(429, "{\"error\":{\"code\":429,\"message\":\"Too many\",\"status\":\"RESOURCE_EXHAUSTED\"}}"));
        responses.add(new Canned(503, "{\"error\":{\"code\":503,\"message\":\"Busy\",\"status\":\"UNAVAILABLE\"}}"));
        responses.add(new Canned(200, GEMINI_ANSWER));
        assertEquals("It is ten.", agent(Provider.GEMINI).run("x"));
        assertEquals(3, requests.size());
    }

    @Test
    void doesNotTryAgainWithAKeyThatIsWrong() {
        responses.add(new Canned(400, "{\"error\":{\"code\":400,\"message\":\"API key not valid.\",\"status\":\"INVALID_ARGUMENT\"}}"));
        assertThrows(RuntimeException.class, () -> agent(Provider.GEMINI).run("x"));
        assertEquals(1, requests.size());
    }

    static final String CLAUDE_CONTENT = """
            [{"type":"thinking","thinking":"","signature":"sig-1"},
             {"type":"text","text":"Let me look."},
             {"type":"tool_use","id":"t1","name":"clock","input":{}}]""";

    static String claude(String stop, String content) {
        return """
                {"id":"m","type":"message","role":"assistant","model":"m","stop_reason":"%s","stop_sequence":null,
                 "content":%s,"usage":{"input_tokens":10,"output_tokens":5}}""".formatted(stop, content);
    }

    @Test
    void claudeFormatGetsItsRepliesBackUnchanged() throws Exception {
        responses.add(new Canned(200, claude("tool_use", CLAUDE_CONTENT)));
        responses.add(new Canned(200, claude("end_turn", "[{\"type\":\"text\",\"text\":\"It is ten.\"}]")));
        assertEquals("It is ten.", agent(Provider.OPENROUTER).run("What time is it?"));

        assertTrue(headers.getFirst().contains("Bearer o-key"), headers.getFirst());
        JsonNode messages = requests.getLast().at("/messages");
        assertEquals(JSON.readTree(CLAUDE_CONTENT), messages.at("/1/content"));
        assertEquals("t1", messages.at("/2/content/0/tool_use_id").asString());
        assertEquals("z-ai/glm-5.3:free", requests.getLast().at("/model").asString());
    }

    @Test
    void needsAKey() {
        var none = new Models(new MockEnvironment());
        for (var provider : List.of(Provider.GEMINI, Provider.OPENROUTER)) {
            assertThrows(IllegalArgumentException.class, () -> none.connect(provider, "x", null));
        }
    }

    @Test
    void estimatesCost() {
        Usage usage = new DefaultUsage(3_000_000, 1_000_000, 4_000_000, null, 1_000_000L, 1_000_000L);
        assertEquals(4 + 0.20 + 5 + 20, Pricing.cost(Provider.CLAUDE, "claude-opus-5-6", usage), 1e-9);
        assertEquals(0, Pricing.cost(Provider.OPENROUTER, "z-ai/glm-5.3:free", usage));
        assertEquals(0, Pricing.cost(Provider.OLLAMA, "gpt-oss:20b", usage));
        assertUnknown(Provider.CLAUDE, "z-ai/glm-5.3:free");
        assertUnknown(Provider.OPENROUTER, "openrouter/auto");
        assertUnknown(Provider.OLLAMA, "gpt-oss:120b-cloud");
    }

    static void assertUnknown(Provider provider, String model) {
        assertThrows(IllegalArgumentException.class,
                () -> Pricing.cost(provider, model, new DefaultUsage(0, 0)));
    }

    @Test
    void givesUpAfterAWhile() {
        var busy = new Canned(429, "{\"error\":{\"code\":429,\"message\":\"Too many\",\"status\":\"X\"}}");
        responses.addAll(List.of(busy, busy, busy, busy, busy, busy, busy, busy));
        assertThrows(AgentStoppedException.class, () -> agent(Provider.GEMINI).run("x"));
        assertEquals(1 + 3, requests.size()); // Google's own library would have tried more often.
    }

    static final Canned FAILURE = new Canned(400, "{\"error\":{\"code\":400,\"message\":\"Broken\",\"status\":\"X\"}}");

    /** Stops after a tool was used, reads the log back from disk, and goes on. */
    void continuesWithTheSameMessages(Provider provider, Canned tool, Canned answer, Path home) throws Exception {
        settings.withProperty("specloop.home", home.toString());
        var runs = new Runs(settings);
        responses.addAll(List.of(tool, FAILURE, answer));
        try (var log = runs.create("1", Start.simple(Start.Command.ASK, ".", "x", provider, "m", false))) {
            assertThrows(AgentStoppedException.class, () -> agent(provider, log).run("What time is it?"));
            log.end(false, "stopped");
        }
        try (var log = runs.reopen("1")) {
            assertEquals("It is ten.", agent(provider, log).run("ignored"));
        }
        assertEquals(3, requests.size());
        assertEquals(requests.get(1), requests.get(2)); // signatures included
    }

    @Test
    void continuesAGeminiRunFromItsLog(@TempDir Path home) throws Exception {
        continuesWithTheSameMessages(Provider.GEMINI, new Canned(200, GEMINI_TOOL),
                new Canned(200, GEMINI_ANSWER), home);
        assertTrue(requests.getLast().toString().contains("c2lnLTE="));
    }

    @Test
    void continuesAClaudeRunFromItsLog(@TempDir Path home) throws Exception {
        continuesWithTheSameMessages(Provider.OPENROUTER, new Canned(200, claude("tool_use", CLAUDE_CONTENT)),
                new Canned(200, claude("end_turn", "[{\"type\":\"text\",\"text\":\"It is ten.\"}]")), home);
        assertTrue(requests.getLast().toString().contains("sig-1"));
    }

    @Test
    void doesNotWaitForALimitThatLastsAllDay() {
        responses.add(new Canned(429, """
                {"error":{"code":429,"message":"Quota exceeded","status":"RESOURCE_EXHAUSTED","details":[
                  {"violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier"}]}]}}"""));
        var e = assertThrows(AgentStoppedException.class, () -> agent(Provider.GEMINI).run("x"));
        assertTrue(e.getMessage().contains("daily limit"));
        assertEquals(1, requests.size());
    }

    @Test
    void waitsAndTriesAgainInTheClaudeFormat() {
        responses.add(new Canned(529, "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Busy\"}}"));
        responses.add(new Canned(200, claude("end_turn", "[{\"type\":\"text\",\"text\":\"It is ten.\"}]")));
        assertEquals("It is ten.", agent(Provider.OPENROUTER).run("x"));
    }

    @Test
    void showsExactlyWhatGoesOverTheWire() {
        var busy = "{\"error\":{\"code\":429,\"message\":\"Too many\",\"status\":\"X\"}}";
        showsTheCalls(Provider.GEMINI, List.of(new Canned(429, busy), new Canned(200, GEMINI_TOOL),
                new Canned(200, GEMINI_ANSWER)));
        showsTheCalls(Provider.OPENROUTER, List.of(new Canned(200, claude("tool_use", CLAUDE_CONTENT)),
                new Canned(200, claude("end_turn", "[{\"type\":\"text\",\"text\":\"It is ten.\"}]"))));
    }

    void showsTheCalls(Provider provider, List<Canned> replies) {
        var sent = new ArrayList<JsonNode>();
        var received = new ArrayList<Canned>();
        var all = new StringBuilder();
        wire = new Wire() {
            @Override
            public void sent(String url, String body) {
                sent.add(JSON.readTree(body));
                all.append(url).append(body);
            }

            @Override
            public void received(int status, String body) {
                received.add(new Canned(status, body));
            }
        };
        requests.clear();
        responses.addAll(replies);
        assertEquals("It is ten.", agent(provider).run("What time is it?"));
        assertEquals(requests, sent);
        assertEquals(replies, received);
        assertTrue(all.toString().contains("Tells the time.")); // the tools are part of it
        assertFalse(all.toString().contains("g-key") || all.toString().contains("o-key"));
    }
}
