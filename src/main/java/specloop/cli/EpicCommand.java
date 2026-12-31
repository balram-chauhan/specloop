package specloop.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;
import java.util.concurrent.Callable;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;
import specloop.delivery.Build;
import specloop.epic.Delivery;
import specloop.epic.Epic;
import specloop.epic.GhCommand;
import specloop.epic.Part;
import specloop.epic.Repository;
import specloop.harness.AgentStoppedException;
import specloop.requirements.Store;
import specloop.runs.Runs;
import specloop.runs.Start;

@Command(name = "epic", mixinStandardHelpOptions = true,
        description = "Deliver work that is too large for one pull request, in one or several repositories.",
        subcommands = {EpicCommand.New.class, EpicCommand.Split.class, EpicCommand.Show.class,
                EpicCommand.Run.class})
final class EpicCommand implements Runnable {

    @Spec CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(System.out);
    }

    /** A repository and its tests belong together, so they are given in pairs. */
    static final class RepositoryOption {

        @Option(names = "--repo", required = true, description = "A git repository on this computer that the epic "
                + "may change. Repeat --repo and --test for each one.")
        Path folder;

        @Option(names = "--test", required = true, description = "The command that runs its tests.")
        String test;
    }

    @Command(name = "new", mixinStandardHelpOptions = true,
            description = "Start an epic, and let the analyst write its requirements.")
    static final class New implements Callable<Integer> {

        @Parameters(index = "0", description = "A new folder for the epic, outside of the repositories.")
        Path folder;

        @Parameters(index = "1", description = "What you want, in quotes.")
        String text;

        @ArgGroup(exclusive = false, multiplicity = "1..*")
        List<RepositoryOption> repositories;

        @Mixin ModelOptions options;

        @Mixin LimitOptions limits;

        @Option(names = "--demo", description = "Use a scripted stand-in. Free, needs no API key.")
        boolean demo;

        private final Worker worker;
        private final Runs runs;

        New(Worker worker, Runs runs) {
            this.worker = worker;
            this.runs = runs;
        }

        @Override
        public Integer call() {
            try {
                if (text.isBlank()) {
                    throw new IllegalArgumentException("Say what you want between the quotes.");
                }
                var chosen = Epic.check(repositories.stream().map(r -> new Epic.Choice(r.folder, r.test)).toList());
                Epic.checkNew(folder, chosen);
                limits.of(options.provider);
                var start = Start.simple(Start.Command.REQUIREMENTS, folder.toAbsolutePath().normalize().toString(),
                        text, options.provider, options.model(), demo);
                var calls = limits.calls();
                var model = worker.connect(start, calls); // Before the folder is made, because a key may be missing.
                var epic = Epic.create(folder, chosen, text);
                System.out.println("The epic is in " + epic.root());
                try (var log = runs.create(runs.newId(), start)) {
                    return worker.work(log, model, calls, limits, false);
                }
            } catch (Exception e) {
                System.err.println(Problems.explain(e));
                return 1;
            }
        }
    }

    @Command(name = "plan", mixinStandardHelpOptions = true,
            description = "Split the approved epic into pull requests, or change how it is split.")
    static final class Split implements Callable<Integer> {

        @Parameters(index = "0", description = "The folder of the epic.")
        Path folder;

        @Parameters(index = "1", arity = "0..1", defaultValue = "",
                description = "What to change in the plan, in quotes. You can also edit plan.md yourself.")
        String comment;

        @Mixin ModelOptions options;

        @Mixin LimitOptions limits;

        @Option(names = "--demo", description = "Use a scripted stand-in. Free, needs no API key.")
        boolean demo;

        private final Worker worker;
        private final Runs runs;

        Split(Worker worker, Runs runs) {
            this.worker = worker;
            this.runs = runs;
        }

        @Override
        public Integer call() {
            try {
                var epic = Epic.open(folder);
                if (epic.approved().all().isEmpty()) {
                    throw new IllegalArgumentException("The requirements of this epic are not approved yet. "
                            + "Correct them with requirements, and then use approve.");
                }
                boolean hasPlan = !epic.plan().parts().isEmpty(); // Also finds a mistake in the file.
                if (!hasPlan && !comment.isBlank()) {
                    throw new IllegalArgumentException("There is no plan to change yet. Leave out the comment first.");
                }
                if (hasPlan && comment.isBlank() && epic.plan().problems(epic).isEmpty()) {
                    throw new IllegalArgumentException("There is a plan already, and it fits. Say what to change, in "
                            + "quotes, or edit " + Epic.PLAN + " yourself.");
                }
                if (new Store(epic.root()).hasDraft()) {
                    System.out.println("Your draft is not approved yet, so this plans the version before it.");
                }
                limits.of(options.provider);
                var start = Start.simple(Start.Command.PLAN, epic.root().toString(), comment, options.provider,
                        options.model(), demo);
                var calls = limits.calls();
                var model = worker.connect(start, calls);
                try (var log = runs.create(runs.newId(), start)) {
                    return worker.work(log, model, calls, limits, false);
                }
            } catch (Exception e) {
                System.err.println(Problems.explain(e));
                return 1;
            }
        }
    }

    @Command(name = "show", mixinStandardHelpOptions = true,
            description = "Show the plan and check it, without any agent. The exit code is 1 if it does not fit.")
    static final class Show implements Callable<Integer> {

        @Parameters(index = "0", description = "The folder of the epic.")
        Path folder;

        @Override
        public Integer call() {
            try {
                return show(Epic.open(folder));
            } catch (Exception e) {
                System.err.println(Problems.explain(e));
                return 1;
            }
        }
    }

    @Command(name = "run", mixinStandardHelpOptions = true,
            description = "Build the parts of the epic, several at a time, and open a pull request for each. "
                    + "Goes on as you merge. To continue after a stop, run it again.")
    static final class Run implements Callable<Integer> {

        @Parameters(index = "0", description = "The folder of the epic.")
        Path folder;

        @Option(names = "--no-wait", description = "Do what can be done now, and end instead of waiting for you.")
        boolean noWait;

        @Option(names = "--parallel", defaultValue = "3", description = "How many parts to build at the same time. "
                + "Use 1 if your model allows only a few calls a minute. Default: ${DEFAULT-VALUE}.")
        int parallel;

        @Option(names = "--every", defaultValue = "60",
                description = "How many seconds to wait between two looks at a pull request. Default: ${DEFAULT-VALUE}.")
        int every;

        @Option(names = "--test-minutes", defaultValue = "10",
                description = "Stop the tests after this long. Default: ${DEFAULT-VALUE}.")
        int testMinutes;

        @Option(names = "--yes", description = "Do not ask before the start.")
        boolean yes;

        @Mixin ModelOptions options;

        @Mixin LimitOptions limits;

        private final Worker worker;
        private final Runs runs;

        Run(Worker worker, Runs runs) {
            this.worker = worker;
            this.runs = runs;
        }

        @Override
        public Integer call() {
            try {
                if (every < 5) {
                    throw new IllegalArgumentException("--every must be at least 5 seconds.");
                }
                if (parallel < 1) {
                    throw new IllegalArgumentException("--parallel must be at least 1.");
                }
                limits.of(options.provider);
                var epic = Epic.open(folder);
                if (epic.approved().all().isEmpty()) {
                    return show(epic);
                }
                if (epic.plan().parts().isEmpty() && plan(epic) != 0) {
                    return 1;
                }
                var gitHub = new GhCommand();
                Delivery.check(epic, gitHub);
                if (!yes && !agreed(epic)) {
                    System.out.println("Nothing was started.");
                    return 1;
                }
                return deliver(epic, gitHub);
            } catch (AgentStoppedException e) {
                System.err.println("\nThe work stopped before it was done. " + e.getMessage()
                        + "\n\nGo on from here with: epic run " + folder);
                return 1;
            } catch (Exception e) {
                System.err.println(Problems.explain(e));
                return 1;
            }
        }

        private int deliver(Epic epic, GhCommand gitHub) throws IOException {
            if (!noWait) {
                System.out.println("\nYou can stop with Ctrl+C at any time, and use epic run again later.");
            }
            var outcome = new Delivery(epic, new Builds(), gitHub, parallel,
                    text -> System.out.println("\n>> " + text + "\n"))
                    .run(noWait ? null : Duration.ofSeconds(every));
            if (outcome == Delivery.Outcome.DONE) {
                System.out.println("\nThe epic is done: every part is merged.");
            } else {
                System.out.println("\nIt is your turn. After you merged or commented, use epic run again.");
            }
            return 0;
        }

        private int plan(Epic epic) throws IOException {
            var start = Start.simple(Start.Command.PLAN, epic.root().toString(), "", options.provider,
                    options.model(), false);
            var calls = limits.calls();
            var model = worker.connect(start, calls);
            try (var log = runs.create(runs.newId(), start)) {
                return worker.work(log, model, calls, limits, false);
            }
        }

        /** Asked once, because the point of an epic is that nobody has to sit next to it. */
        private boolean agreed(Epic epic) {
            System.out.println("\nThis works by itself until you have to decide on a pull request. It will, in your name "
                    + "and\nwith your access to this computer:\n");
            epic.repositories().forEach(r -> System.out.printf("  in %s: push branches, open pull requests, and run "
                    + "code that agents wrote, with: %s%n", r.name(), r.test()));
            System.out.printf("%nIt never merges. Each build stops at $%.2f, and up to %d work at the same time."
                    + "%nStart? [y/N]: ", limits.total(), parallel);
            System.out.flush();
            var in = new Scanner(System.in);
            String answer = in.hasNextLine() ? in.nextLine().strip().toLowerCase(Locale.ROOT) : "";
            return answer.equals("y") || answer.equals("yes");
        }

        /** Every build is a run like any other, so it can be looked at with the runs command. */
        private final class Builds implements Delivery.Builds {

            @Override
            public String create(Build.Job job, Repository repository, String title) throws IOException {
                String id = runs.newId();
                var start = new Start(Start.Command.PART, job.root().toString(),
                        job.from() == null ? title : job.comment(), options.provider, options.model(), false,
                        repository.test(), testMinutes, "specloop/" + id, job.base(), job.from());
                worker.connect(start, null); // A key may be missing.
                runs.create(id, start).close();
                return id;
            }

            @Override
            public void work(String run, Part part, Build.Context context, Delivery.Then then)
                    throws IOException {
                var out = LabelledOutput.of(System.out, "[" + part.id() + "] ");
                var calls = limits.calls(out);
                var model = worker.connect(runs.get(run).start(), calls);
                try (var log = runs.reopen(run)) {
                    worker.part(log, model, calls, limits, context, then, out);
                }
            }

            @Override
            public boolean hasWritten(String run) throws IOException {
                return runs.get(run).hasWritten();
            }
        }
    }

    /** @return the exit code: 0 if the epic can be built this way */
    static int show(Epic epic) throws IOException {
        if (epic.approved().all().isEmpty()) {
            System.out.println("\nThe requirements are not approved yet. Next: requirements <folder> --show, "
                    + "and then approve <folder>");
            return 1;
        }
        var parts = epic.plan().parts();
        var progress = epic.progress();
        if (parts.isEmpty()) {
            System.out.println("\nThere is no plan yet. Next: epic plan <folder>");
            return 1;
        }
        System.out.println("\nPull requests. Those without \"after\" can be built at the same time:\n");
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            var started = progress.of(part.id());
            System.out.printf("%2d. %s  %s%n    in %s, %d %s, for %s%s%n", i + 1, part.id(), part.title(),
                    part.repository(), part.points().size(), part.points().size() == 1 ? "point" : "points",
                    String.join(", ", part.fulfils()), started == null
                            ? part.after().isEmpty() ? "" : "\n    after " + String.join(", ", part.after()) : "\n    " + switch (started.state()) {
                        case BUILDING -> "being built";
                        case OPEN -> "waiting for you: " + started.url();
                        case MERGED -> "merged: " + started.url();
                    });
        }
        var problems = epic.plan().problems(epic);
        if (!problems.isEmpty()) {
            BuildCommand.list("This does not fit:", problems);
            System.out.println("\nCorrect it yourself, or let an agent do it: epic plan <folder>");
            return 1;
        }
        System.out.printf("""

                To build them:                    epic run <folder>

                The plan is in %s. You do not have to change anything, but you can:
                  edit the file yourself, then:   epic show <folder>
                  change it in words:             epic plan <folder> "..."
                  see what changed:               git log -p %s   (in the epic's folder)
                """, epic.root().resolve(Epic.PLAN), Epic.PLAN);
        return 0;
    }
}
