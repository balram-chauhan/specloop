package specloop.cli;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

@Command(name = "specloop", mixinStandardHelpOptions = true, version = "0.7.0",
        description = "Agents that help you build software.",
        subcommands = {RequirementsCommand.class, ApproveCommand.class, BuildCommand.class, EpicCommand.class,
                MaintainCommand.class, ReviewCommand.class, AskCommand.class, ChangeCommand.class, ResumeCommand.class,
                RunsCommand.class, EvalCommand.class})
public final class RootCommand implements Runnable {

    @Spec CommandSpec spec;

    /** Without a command there is nothing to do but show what is possible. */
    @Override
    public void run() {
        spec.commandLine().usage(System.out);
    }
}
