package specloop.runs;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.List;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.part.MessagePart;

/** One line in the log of a run. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "event")
@JsonSubTypes({
    @JsonSubTypes.Type(value = Event.Started.class, name = "started"),
    @JsonSubTypes.Type(value = Event.Continued.class, name = "continued"),
    @JsonSubTypes.Type(value = Event.Said.class, name = "said"),
    @JsonSubTypes.Type(value = Event.Called.class, name = "called"),
    @JsonSubTypes.Type(value = Event.Noted.class, name = "noted"),
    @JsonSubTypes.Type(value = Event.Wrote.class, name = "wrote"),
    @JsonSubTypes.Type(value = Event.Ended.class, name = "ended")
})
public sealed interface Event {

    record Started(String at, Start start) implements Event {}

    record Continued(String at) implements Event {}

    /**
     * A message, in the parts it is made of. Some parts hold data that only the provider understands,
     * such as a signature, and it must get those back exactly as they were.
     *
     * @param tokens how long the conversation was with this message, or 0 if that is not known
     */
    record Said(MessageType role, List<MessagePart> parts, long tokens) implements Event {

        static Said of(Message message, long tokens) {
            List<MessagePart> parts = switch (message) {
                case AssistantMessage assistant -> assistant.getParts();
                case ToolResponseMessage results -> results.getParts();
                case SystemMessage system -> system.getParts();
                case UserMessage user -> user.getParts();
                default -> throw new IllegalArgumentException("Unknown message: " + message.getMessageType());
            };
            return new Said(message.getMessageType(), parts, tokens);
        }

        public Message message() {
            return switch (role) {
                case ASSISTANT -> AssistantMessage.builder().parts(parts).build();
                case TOOL -> ToolResponseMessage.builder().parts(parts).build();
                case SYSTEM -> new SystemMessage(text());
                case USER -> new UserMessage(text());
            };
        }

        private String text() {
            return AssistantMessage.builder().parts(parts).build().getText();
        }
    }

    /** One call to the model, with what it cost. */
    record Called(long read, long cached, long written, double dollars) implements Event {}

    record Noted(int covers, String text) implements Event {}

    /** The agent is about to write this file for the first time. */
    record Wrote(String file) implements Event {}

    /** @param finished false if the run stopped early and can be continued */
    record Ended(boolean finished, String summary) implements Event {}
}
