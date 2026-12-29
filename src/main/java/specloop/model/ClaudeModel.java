package specloop.model;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlock;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Claude, or another model behind an address that understands Claude's message format, through
 * Anthropic's Java SDK. This class only translates between our types and theirs. A provider with a
 * format of its own would need one more class like it.
 */
public final class ClaudeModel implements Model {

    /** The longest reply we accept, in tokens. */
    private static final long MAX_OUTPUT = 16_000;

    private final Provider provider;
    private final AnthropicClient client;
    private final String name;

    public ClaudeModel(Provider provider, AnthropicClient client, String name) {
        this.provider = provider;
        this.client = client;
        this.name = name;
    }

    @Override
    public Reply send(String instructions, List<Message> conversation, List<ToolSpec> tools) {
        var request = MessageCreateParams.builder()
                .model(name)
                .maxTokens(MAX_OUTPUT)
                .system(instructions);
        if (provider == Provider.CLAUDE) {
            // Each call repeats the conversation. Caching makes the repeated part cheap.
            request.cacheControl(CacheControlEphemeral.builder().build());
        }
        tools.forEach(tool -> request.addTool(toClaude(tool)));
        conversation.forEach(message -> request.addMessage(toClaude(message)));

        try {
            return fromClaude(client.messages().create(request.build()));
        } catch (UnauthorizedException e) {
            throw new ModelException(provider.label
                    + " did not accept your sign-in. The README explains how to set it up.", e);
        } catch (RateLimitException e) {
            throw new ModelException(provider.label
                    + " says you reached a rate limit: " + e.getMessage(), e);
        } catch (AnthropicServiceException e) {
            throw new ModelException(provider.label + " returned an error: " + e.getMessage(), e);
        } catch (AnthropicIoException e) {
            throw new ModelException("Could not reach " + provider.label + ": " + e.getMessage(), e);
        } catch (AnthropicException e) {
            throw new ModelException(
                    "The call to " + provider.label + " failed: " + e.getMessage(), e);
        }
    }

    // --- our types to Claude's ---------------------------------------------------------------

    private static MessageParam toClaude(Message message) {
        return switch (message) {
            case Message.User user -> MessageParam.ofUser(user.text());
            case Reply reply -> ((com.anthropic.models.messages.Message) reply.original()).toParam();
            case Message.ToolResults results -> MessageParam.ofUserOfContentBlockParams(
                    results.results().stream().map(ClaudeModel::toClaude).toList());
        };
    }

    private static ContentBlockParam toClaude(ToolResult result) {
        return ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
                .toolUseId(result.callId())
                .content(result.text())
                .isError(result.isError())
                .build());
    }

    private static Tool toClaude(ToolSpec tool) {
        var properties = Tool.InputSchema.Properties.builder();
        for (var parameter : tool.parameters()) {
            properties.putAdditionalProperty(parameter.name(), JsonValue.from(Map.of(
                    "type", parameter.type().name().toLowerCase(),
                    "description", parameter.description())));
        }
        return Tool.builder()
                .name(tool.name())
                .description(tool.description())
                .inputSchema(Tool.InputSchema.builder()
                        .properties(properties.build())
                        .required(tool.parameters().stream()
                                .filter(ToolSpec.Parameter::required)
                                .map(ToolSpec.Parameter::name)
                                .toList())
                        .build())
                .build();
    }

    // --- Claude's types to ours --------------------------------------------------------------

    private static Reply fromClaude(com.anthropic.models.messages.Message message) {
        String text = message.content().stream()
                .flatMap(block -> block.text().stream())
                .map(TextBlock::text)
                .collect(Collectors.joining("\n"));
        List<ToolCall> calls = message.content().stream()
                .map(ContentBlock::toolUse)
                .flatMap(Optional::stream)
                .map(ClaudeModel::fromClaude)
                .toList();
        var usage = message.usage();
        return new Reply(
                text,
                calls,
                message.stopReason().map(ClaudeModel::fromClaude).orElse(Reply.Stop.OTHER),
                new Usage(
                        usage.inputTokens(),
                        usage.cacheReadInputTokens().orElse(0L),
                        usage.cacheCreationInputTokens().orElse(0L),
                        usage.outputTokens()),
                message);
    }

    @SuppressWarnings("unchecked")
    private static ToolCall fromClaude(ToolUseBlock block) {
        return new ToolCall(block.id(), block.name(), block._input().convert(Map.class));
    }

    private static Reply.Stop fromClaude(StopReason reason) {
        if (reason.equals(StopReason.END_TURN)) return Reply.Stop.DONE;
        if (reason.equals(StopReason.TOOL_USE)) return Reply.Stop.TOOLS;
        if (reason.equals(StopReason.MAX_TOKENS)) return Reply.Stop.TOO_LONG;
        if (reason.equals(StopReason.REFUSAL)) return Reply.Stop.REFUSED;
        return Reply.Stop.OTHER;
    }
}
