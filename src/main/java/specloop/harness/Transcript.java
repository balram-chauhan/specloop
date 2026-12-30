package specloop.harness;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.ai.chat.messages.Message;

/**
 * Everything that was said in one run, in order. Entries are only ever added. This one is kept in
 * memory, and {@code RunLog} also writes it to a file.
 */
public class Transcript {

    /**
     * What the agent wrote down when the conversation became too long.
     *
     * @param covers how many messages, from the start, the notes replace
     */
    public record Notes(int covers, String text) {}

    private final List<Message> messages = new ArrayList<>();
    private Notes notes;
    private long tokens;

    /** @param tokens how long the conversation is with this message, or 0 if that is not known */
    public void add(Message message, long tokens) {
        messages.add(message);
        if (tokens > 0) {
            this.tokens = tokens;
        }
    }

    public void replaceStartWith(Notes notes) {
        this.notes = notes;
        this.tokens = 0;
    }

    public List<Message> messages() {
        return Collections.unmodifiableList(messages);
    }

    /** The latest notes, or null if there are none. */
    public Notes notes() {
        return notes;
    }

    /** How long the conversation was at the last count, as the model sees it. */
    public long tokens() {
        return tokens;
    }
}
