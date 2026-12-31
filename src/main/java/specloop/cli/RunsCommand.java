package specloop.cli;

import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;
import specloop.runs.Event;
import specloop.runs.Runs;
import specloop.runs.Start;

@Command(name = "runs", mixinStandardHelpOptions = true,
        description = "List earlier runs, or show everything that happened in one.")
final class RunsCommand implements Callable<Integer> {

    @Parameters(index = "0", arity = "0..1", description = "Show this run.")
    String id;

    private final Runs runs;

    RunsCommand(Runs runs) {
        this.runs = runs;
    }

    @Override
    public Integer call() {
        try {
            if (id == null) {
                list(runs.all());
            } else {
                var run = runs.get(id);
                show(run.events().getFirst());
                run.steps().forEach((name, events) -> {
                    System.out.println("\n===== step " + name + " =====");
                    events.stream().skip(1).forEach(RunsCommand::show);
                });
                run.events().stream().skip(1).forEach(RunsCommand::show);
                var calls = runs.find(id).resolve(CallFiles.FOLDER);
                if (Files.isDirectory(calls)) {
                    System.out.println("\nThe full requests and responses are in " + calls);
                }
            }
            return 0;
        } catch (Exception e) {
            System.err.println(Problems.explain(e));
            return 1;
        }
    }

    private static void list(List<Runs.Run> all) {
        if (all.isEmpty()) {
            System.out.println("There are no runs yet.");
        }
        for (var run : all) {
            String task = describe(run.start()).replaceAll("\\s+", " ").strip();
            System.out.printf("%s  %-11s  %-12s  $%.4f  %s%n", run.id(), lower(run.state()),
                    lower(run.start().command()), run.dollars(),
                    task.length() > 60 ? task.substring(0, 57) + "..." : task);
        }
    }

    static String describe(Start start) {
        return !start.task().isEmpty() ? start.task() : switch (start.command()) {
            case REQUIREMENTS -> "(check of the edited draft)";
            case PLAN -> "(the plan of an epic)";
            case BUILD -> "(the approved requirements)";
            case MAINTAIN -> "(maintenance)";
            default -> "";
        };
    }

    private static void show(Event event) {
        System.out.println(switch (event) {
            case Event.Started e -> "[started " + e.at() + "] " + lower(e.start().command()) + " in "
                    + e.start().folder() + ", with " + (e.start().demo() ? "the stand-in" : e.start().model());
            case Event.Continued e -> "\n[continued " + e.at() + "]";
            case Event.Said e -> "\n[" + lower(e.role()) + "]\n" + describe(e.message());
            case Event.Called e -> "\n[model call] read %,d tokens (%,d from cache), wrote %,d, $%.4f"
                    .formatted(e.read(), e.cached(), e.written(), e.dollars());
            case Event.Noted e -> "\n[notes, replacing the first " + e.covers() + " messages]\n" + e.text();
            case Event.Wrote e -> "\n[first change to " + e.file() + "]";
            case Event.Ended e -> "\n[" + (e.finished() ? "finished" : "stopped") + "] " + e.summary();
        });
    }

    private static String describe(Message message) {
        var text = new StringBuilder(message.getText() == null ? "" : message.getText());
        if (message instanceof AssistantMessage assistant) {
            assistant.getToolCalls().forEach(call ->
                    text.append("\nuses ").append(call.name()).append(' ').append(call.arguments()));
        }
        if (message instanceof ToolResponseMessage results) {
            text.setLength(0);
            results.getResponses().forEach(result ->
                    text.append('\n').append(result.name()).append(" returned:\n").append(result.responseData()));
        }
        return text.toString().strip();
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
