package specloop;

import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.mock.env.MockEnvironment;
import specloop.harness.Agent;
import specloop.harness.Limits;
import specloop.model.Provider;
import specloop.model.ScriptedModel;
import specloop.runs.RunLog;
import specloop.runs.Runs;
import specloop.runs.Start;
import specloop.runs.Steps;

/** Plays every role of a build. Without a script, a role does the least that is allowed. */
public final class RoleScripts {

    public static final List<Function<List<Message>, ChatResponse>> NOTHING_FOUND =
            List.of(c -> callTool("report_findings", "{\"findings\":[]}"), c -> answer("Fine."));

    private final Steps steps;
    private final Deque<List<Function<List<Message>, ChatResponse>>> developers = new ArrayDeque<>();
    private final Deque<List<Function<List<Message>, ChatResponse>>> bugReviewers = new ArrayDeque<>();
    private final Deque<List<Function<List<Message>, ChatResponse>>> verifiers = new ArrayDeque<>();
    private final Deque<List<Function<List<Message>, ChatResponse>>> analysts = new ArrayDeque<>();
    /** The instructions and the task of every agent, in order. */
    public final List<String> conversations = Collections.synchronizedList(new ArrayList<>());
    public double dollarsPerCall;

    public RoleScripts(Path home) throws IOException {
        var runs = new Runs(new MockEnvironment().withProperty("specloop.home", home.toString()));
        var log = runs.create("1", Start.simple(Start.Command.BUILD, "/p", "", Provider.GEMINI, "m", true));
        steps = new Steps(log, this::agent, 1, name -> {});
    }

    public Agent agent(String instructions, List<?> tools, RunLog log, double dollars) {
        return new Agent(new ScriptedModel(script(instructions)), instructions, tools, new Limits(20, dollars),
                usage -> dollarsPerCall, log, log);
    }

    public Steps steps() {
        return steps;
    }

    public void developer(List<Function<List<Message>, ChatResponse>> script) {
        developers.add(script);
    }

    public void bugReviewer(List<Function<List<Message>, ChatResponse>> script) {
        bugReviewers.add(script);
    }

    public void verifier(List<Function<List<Message>, ChatResponse>> script) {
        verifiers.add(script);
    }

    public void analyst(List<Function<List<Message>, ChatResponse>> script) {
        analysts.add(script);
    }

    public boolean asked(String text) {
        return conversations.stream().anyMatch(c -> c.contains(text));
    }

    private synchronized List<Function<List<Message>, ChatResponse>> script(String instructions) {
        List<Function<List<Message>, ChatResponse>> script;
        if (instructions.startsWith("You are an architect")) {
            script = List.of(c -> callTool("save_plan", """
                    {"approach":"","tasks":[{"title":"Build it","details":"","points":[%s]}]}""".formatted(
                    Pattern.compile("(?m)^- (REQ-\\d+\\.\\d+): ").matcher(c.get(1).getText()).results()
                            .map(id -> '"' + id.group(1) + '"').collect(Collectors.joining(",")))),
                    c -> answer("Planned."));
        } else if (instructions.startsWith("You are a developer")) {
            script = developers.isEmpty() ? List.of(c -> answer("I did nothing.")) : developers.poll();
        } else if (instructions.startsWith("You are an analyst")) {
            script = analysts.poll();
        } else if (instructions.startsWith("You check what reviewers said")) {
            script = verifiers.poll();
        } else if (instructions.contains("where does this break") && !bugReviewers.isEmpty()) {
            script = bugReviewers.poll();
        } else {
            script = NOTHING_FOUND;
        }
        var recorded = new ArrayList<>(script);
        recorded.set(0, conversation -> {
            conversations.add(conversation.stream().map(Message::getText).collect(Collectors.joining("\n")));
            return script.getFirst().apply(conversation);
        });
        return recorded;
    }
}
