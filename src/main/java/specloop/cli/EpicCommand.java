package specloop.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;
import specloop.epic.Epic;
import specloop.requirements.Store;
import specloop.runs.Runs;
import specloop.runs.Start;

@Command(name = "epic", mixinStandardHelpOptions = true,
        description = "Plan work that is too large for one pull request, in one or several repositories.",
        subcommands = {EpicCommand.New.class, EpicCommand.Split.class, EpicCommand.Show.class})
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

    /** @return the exit code: 0 if the epic can be built this way */
    static int show(Epic epic) throws IOException {
        if (epic.approved().all().isEmpty()) {
            System.out.println("\nThe requirements are not approved yet. Next: requirements <folder> --show, "
                    + "and then approve <folder>");
            return 1;
        }
        var parts = epic.plan().parts();
        if (parts.isEmpty()) {
            System.out.println("\nThere is no plan yet. Next: epic plan <folder>");
            return 1;
        }
        System.out.println("\nPull requests, in this order:\n");
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            System.out.printf("%2d. %s  %s%n    in %s, %d %s, for %s%n", i + 1, part.id(), part.title(),
                    part.repository(), part.points().size(), part.points().size() == 1 ? "point" : "points",
                    String.join(", ", part.fulfils()));
        }
        var problems = epic.plan().problems(epic);
        if (!problems.isEmpty()) {
            BuildCommand.list("This does not fit:", problems);
            System.out.println("\nCorrect it yourself, or let an agent do it: epic plan <folder>");
            return 1;
        }
        System.out.printf("""

                The plan is in %s. You do not have to change anything, but you can:
                  edit the file yourself, then:   epic show <folder>
                  change it in words:             epic plan <folder> "..."
                  see what changed:               git log -p %s   (in the epic's folder)
                """, epic.root().resolve(Epic.PLAN), Epic.PLAN);
        return 0;
    }
}
