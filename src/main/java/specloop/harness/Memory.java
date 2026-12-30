package specloop.harness;

import java.util.ArrayList;
import java.util.List;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import specloop.harness.Transcript.Notes;

/**
 * Records the conversation, and decides how much of it the model gets to see.
 *
 * <p>A model can read only so much at once, and every call sends the whole conversation again, so a
 * long one is slow and expensive. When it passes the limit, the agent writes notes for itself and
 * starts a new, short conversation from them. The transcript still holds everything.
 */
final class Memory implements CallAdvisor {

    static final String WRITE_NOTES = """
            This conversation is getting too long, so it will now be replaced by notes that you write. \
            Do not use any tools in this reply. Write down everything you need to finish the task \
            without this conversation: what you have done, which files you changed and how, what you \
            found out and where, what the tests said last, and what is left to do.""";

    private static final String GO_ON_FROM_NOTES = """


            ---
            You have already worked on this. To save space, that conversation was replaced by the \
            notes you wrote. Continue from them. You can read files again.

            """;

    private final Transcript transcript;
    private final long maxTokens;
    private final AgentListener listener;

    Memory(Transcript transcript, long maxTokens, AgentListener listener) {
        this.transcript = transcript;
        this.maxTokens = maxTokens;
        this.listener = listener;
    }

    /** Inside the loop, but outside the guard, so that the guard also counts the call for the notes. */
    @Override
    public int getOrder() {
        return ToolCallingAdvisor.DEFAULT_ORDER + 50;
    }

    @Override
    public String getName() {
        return "memory";
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        // Spring AI's loop always passes the full conversation. What we do not have yet is new.
        List<Message> all = request.prompt().getInstructions();
        for (Message message : all.subList(transcript.messages().size(), all.size())) {
            transcript.add(message, 0);
        }
        if (transcript.tokens() > maxTokens) {
            writeNotes(request, chain);
        }
        var response = ask(request, chain, visible());
        var usage = response.chatResponse().getMetadata().getUsage();
        transcript.add(response.chatResponse().getResult().getOutput(), usage.getTotalTokens());
        return response;
    }

    /** What the model is sent: everything, or the task with the latest notes and what came after. */
    private List<Message> visible() {
        List<Message> all = transcript.messages();
        Notes notes = transcript.notes();
        if (notes == null) {
            return all;
        }
        var visible = new ArrayList<Message>();
        visible.add(all.get(0)); // the instructions
        visible.add(new UserMessage(all.get(1).getText() + GO_ON_FROM_NOTES + notes.text()));
        visible.addAll(all.subList(notes.covers(), all.size()));
        return visible;
    }

    private void writeNotes(ChatClientRequest request, CallAdvisorChain chain) {
        var messages = new ArrayList<>(visible());
        messages.add(new UserMessage(WRITE_NOTES));
        // Some models use a tool anyway, so give them a second chance.
        for (int attempt = 0; attempt < 2; attempt++) {
            AssistantMessage reply = ask(request, chain, messages).chatResponse().getResult().getOutput();
            if (reply.getText() != null && !reply.getText().isBlank()) {
                long before = transcript.tokens();
                transcript.replaceStartWith(new Notes(transcript.messages().size(), reply.getText().strip()));
                listener.onNotes(before, reply.getText().strip());
                return;
            }
        }
        throw new AgentStoppedException("The conversation became too long, and the model did not write "
                + "notes to continue from. A higher --max-context may help.");
    }

    private ChatClientResponse ask(ChatClientRequest request, CallAdvisorChain chain, List<Message> messages) {
        return chain.copy(this).nextCall(request.mutate()
                .prompt(new Prompt(List.copyOf(messages), request.prompt().getOptions()))
                .build());
    }
}
