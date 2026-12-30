package specloop.runs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import specloop.harness.Agent;
import specloop.harness.AgentStoppedException;

/**
 * Runs work that takes several agents, one step at a time, and remembers the result of each step.
 *
 * <p>To go on after a stop, the program simply starts from the top. Steps that were finished give their
 * saved result at once, and the one that was interrupted goes on from its own log. That only works
 * if the program takes the same way again, so every decision between steps must depend on nothing but
 * the results of earlier steps.
 */
public final class Steps {

    static final String FOLDER = "steps";

    /** Creates an agent that keeps its conversation in the given log. */
    @FunctionalInterface
    public interface Agents {
        Agent create(String instructions, List<?> tools, RunLog log, double maxDollars);
    }

    @FunctionalInterface
    public interface Work<T> {
        T run(Step step) throws IOException;
    }

    /** What the work inside one step can use. */
    public final class Step {

        private final RunLog log;

        private Step(RunLog log) {
            this.log = log;
        }

        /** An agent with a fresh conversation. It knows nothing about the other steps. */
        public Agent agent(String instructions, List<?> tools) {
            double left = maxDollars - spent();
            if (left <= 0) {
                throw new AgentStoppedException("The whole run reached the spending limit of $%.2f."
                        .formatted(maxDollars));
            }
            var agent = agents.create(instructions, tools, log, left);
            created.add(agent);
            return agent;
        }

        public <T> Answer<T> answer(Class<T> type) {
            return new Answer<>(log.folder().resolve("answer.json"), type);
        }

        public RunLog log() {
            return log;
        }
    }

    private final RunLog run;
    private final Agents agents;
    private final double maxDollars;
    private final Consumer<String> progress;
    private final List<Agent> created = new ArrayList<>();
    private int number;

    /**
     * @param maxDollars for all agents together
     * @param progress told the name of each step when it starts
     */
    public Steps(RunLog run, Agents agents, double maxDollars, Consumer<String> progress) {
        this.run = run;
        this.agents = agents;
        this.maxDollars = maxDollars;
        this.progress = progress;
    }

    public <T> T step(String name, Class<T> type, Work<T> work) throws IOException {
        Path folder = run.folder().resolve(FOLDER).resolve("%02d-%s".formatted(++number, name));
        var result = new Answer<>(folder.resolve("result.json"), type);
        if (result.exists()) {
            progress.accept(name + " (done earlier)");
            return result.get();
        }
        progress.accept(name);
        Files.createDirectories(folder);
        try (var log = RunLog.openStep(folder, run.start())) {
            T value;
            try {
                value = work.run(new Step(log));
            } catch (AgentStoppedException e) {
                log.end(false, e.getMessage());
                throw e;
            }
            result.write(value);
            log.end(true, "");
            return value;
        }
    }

    /** Where the run may keep other files. */
    public Path folder() {
        return run.folder();
    }

    /** Whether an agent has written anything before this run was continued. */
    public boolean hasWritten() throws IOException {
        return read(run.folder()).values().stream().flatMap(List::stream).anyMatch(Event.Wrote.class::isInstance);
    }

    public int calls() {
        return created.stream().mapToInt(Agent::calls).sum();
    }

    /** Dollars spent by all agents since the program was started. */
    public double spent() {
        return created.stream().mapToDouble(Agent::spent).sum();
    }

    /** The events of every step so far, in order. Empty for a run with a single agent. */
    static Map<String, List<Event>> read(Path run) throws IOException {
        var steps = new LinkedHashMap<String, List<Event>>();
        if (Files.isDirectory(run.resolve(FOLDER))) {
            List<Path> folders;
            try (var all = Files.list(run.resolve(FOLDER))) {
                folders = all.filter(RunLog::isIn).sorted().toList();
            }
            for (Path folder : folders) {
                steps.put(folder.getFileName().toString(), RunLog.read(folder));
            }
        }
        return steps;
    }
}
