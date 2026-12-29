package specloop.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Google Gemini, over plain HTTP. {@link ClaudeModel} leaves the web request to a library. This
 * class writes it out, so you can see that calling a model is only sending and receiving JSON.
 */
public final class GeminiModel implements Model {

    public static final String ADDRESS = "https://generativelanguage.googleapis.com/v1beta";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_OUTPUT = 16_000;
    private static final int ATTEMPTS = 3;

    private final HttpClient http = HttpClient.newHttpClient();
    private final URI uri;
    private final String key;
    private final Duration pause;

    /**
     * @param address where Gemini is, normally {@link #ADDRESS}
     * @param pause how long to wait before trying again when Google is overloaded
     */
    public GeminiModel(String address, String key, String name, Duration pause) {
        this.uri = URI.create(address + "/models/" + name + ":generateContent");
        this.key = key;
        this.pause = pause;
    }

    @Override
    public Reply send(String instructions, List<Message> conversation, List<ToolSpec> tools) {
        return fromGemini(post(request(instructions, conversation, tools)));
    }

    // --- the web request ---------------------------------------------------------------------

    private JsonNode post(ObjectNode body) {
        var request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMinutes(5))
                .header("content-type", "application/json")
                .header("x-goog-api-key", key)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        try {
            for (int attempt = 1; ; attempt++) {
                var response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    return JSON.readTree(response.body());
                }
                boolean overloaded = response.statusCode() >= 500;
                if (!overloaded || attempt == ATTEMPTS) {
                    throw new ModelException(explain(response), null);
                }
                Thread.sleep(pause.multipliedBy(attempt));
            }
        } catch (JsonProcessingException e) {
            throw new ModelException("Gemini sent a reply that is not valid JSON.", e);
        } catch (IOException e) {
            throw new ModelException("Could not reach Gemini: " + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModelException("The call to Gemini was interrupted.", e);
        }
    }

    private static String explain(HttpResponse<String> response) {
        String message;
        try {
            message = JSON.readTree(response.body()).at("/error/message").asText();
        } catch (JsonProcessingException e) {
            message = "";
        }
        String reason = response.statusCode() == 429
                ? "Gemini says you reached a limit of your plan"
                : "Gemini returned error " + response.statusCode();
        return reason + (message.isBlank() ? "." : ": " + message);
    }

    // --- our types to Gemini's ---------------------------------------------------------------

    private static ObjectNode request(
            String instructions, List<Message> conversation, List<ToolSpec> tools) {
        var body = JSON.createObjectNode();
        body.putObject("systemInstruction").putArray("parts").addObject().put("text", instructions);
        body.putObject("generationConfig").put("maxOutputTokens", MAX_OUTPUT);
        var declarations = body.putArray("tools").addObject().putArray("functionDeclarations");
        tools.forEach(tool -> describe(tool, declarations.addObject()));

        var contents = body.putArray("contents");
        // A result must repeat the name of its tool, so remember what each call asked for.
        Map<String, JsonNode> calls = new HashMap<>();
        for (Message message : conversation) {
            switch (message) {
                case Message.User user ->
                        addContent(contents).addObject().put("text", user.text());
                case Reply reply -> {
                    // Sent back exactly as it came. Gemini puts a signature on its tool requests
                    // and refuses the conversation when that is missing.
                    var original = (JsonNode) reply.original();
                    contents.add(original);
                    var asked = functionCalls(original);
                    for (int i = 0; i < asked.size(); i++) {
                        calls.put(reply.toolCalls().get(i).id(), asked.get(i));
                    }
                }
                case Message.ToolResults results -> {
                    var parts = addContent(contents);
                    results.results().forEach(result ->
                            describe(result, calls.get(result.callId()), parts.addObject()));
                }
            }
        }
        return body;
    }

    private static ArrayNode addContent(ArrayNode contents) {
        return contents.addObject().put("role", "user").putArray("parts");
    }

    private static void describe(ToolSpec tool, ObjectNode declaration) {
        declaration.put("name", tool.name()).put("description", tool.description());
        if (tool.parameters().isEmpty()) {
            return;
        }
        var schema = declaration.putObject("parametersJsonSchema").put("type", "object");
        var properties = schema.putObject("properties");
        var required = schema.putArray("required");
        for (var parameter : tool.parameters()) {
            properties.putObject(parameter.name())
                    .put("type", parameter.type().name().toLowerCase())
                    .put("description", parameter.description());
            if (parameter.required()) {
                required.add(parameter.name());
            }
        }
    }

    private static void describe(ToolResult result, JsonNode call, ObjectNode part) {
        var response = part.putObject("functionResponse");
        response.put("name", call.path("name").asText());
        if (call.hasNonNull("id")) {
            response.set("id", call.get("id"));
        }
        response.putObject("response").put(result.isError() ? "error" : "output", result.text());
    }

    // --- Gemini's types to ours --------------------------------------------------------------

    private static Reply fromGemini(JsonNode response) {
        var candidate = response.at("/candidates/0");
        var content = candidate.path("content");

        var text = new StringBuilder();
        for (JsonNode part : content.path("parts")) {
            // Parts marked as thought are notes on its reasoning, not the answer.
            if (part.has("text") && !part.path("thought").asBoolean()) {
                text.append(part.get("text").asText());
            }
        }
        List<ToolCall> calls = new ArrayList<>();
        for (JsonNode call : functionCalls(content)) {
            calls.add(new ToolCall(
                    call.path("id").asText(UUID.randomUUID().toString()),
                    call.path("name").asText(),
                    arguments(call.path("args"))));
        }
        return new Reply(text.toString(), calls, stop(response, candidate, !calls.isEmpty()),
                usage(response.path("usageMetadata")), content);
    }

    private static List<JsonNode> functionCalls(JsonNode content) {
        List<JsonNode> calls = new ArrayList<>();
        for (JsonNode part : content.path("parts")) {
            if (part.has("functionCall")) {
                calls.add(part.get("functionCall"));
            }
        }
        return calls;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> arguments(JsonNode args) {
        return args.isObject() ? JSON.convertValue(args, Map.class) : Map.of();
    }

    private static Reply.Stop stop(JsonNode response, JsonNode candidate, boolean wantsTools) {
        if (response.at("/promptFeedback").hasNonNull("blockReason")) {
            return Reply.Stop.REFUSED;
        }
        return switch (candidate.path("finishReason").asText()) {
            // Gemini has no separate reason for "waiting for tools".
            case "STOP" -> wantsTools ? Reply.Stop.TOOLS : Reply.Stop.DONE;
            case "MAX_TOKENS" -> Reply.Stop.TOO_LONG;
            case "SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "RECITATION" ->
                    Reply.Stop.REFUSED;
            default -> Reply.Stop.OTHER;
        };
    }

    private static Usage usage(JsonNode usage) {
        long cached = usage.path("cachedContentTokenCount").asLong();
        return new Usage(
                usage.path("promptTokenCount").asLong() - cached,
                cached,
                0,
                usage.path("candidatesTokenCount").asLong()
                        + usage.path("thoughtsTokenCount").asLong());
    }
}
