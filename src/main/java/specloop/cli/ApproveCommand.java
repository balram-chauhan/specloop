package specloop.cli;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Scanner;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import specloop.requirements.Changes;
import specloop.requirements.Store;

/** Only a person can do this. No agent has a tool for it. */
@Command(name = "approve", mixinStandardHelpOptions = true,
        description = "Accept the draft requirements, and commit them to the project.")
final class ApproveCommand implements Callable<Integer> {

    @Parameters(index = "0", description = "The project.")
    Path folder;

    @Option(names = "--yes", description = "Do not ask again.")
    boolean yes;

    @Override
    public Integer call() {
        try {
            var store = new Store(folder);
            var draft = store.draft();
            store.check(draft);
            System.out.println("You are about to approve:\n\n" + Changes.between(store.approved(), draft.requirements()));
            if (draft.requirements().technology().isEmpty() && store.isNewProject()) {
                System.out.println("No language is chosen, so the agents that build this will pick one.\n");
            }
            RequirementsCommand.list("These questions are still open:", draft.questions());
            RequirementsCommand.list("You also accept these assumptions:", draft.assumptions());
            if (!yes) {
                System.out.print("Approve and commit " + Store.APPROVED + "? [y/N]: ");
                System.out.flush();
                var in = new Scanner(System.in);
                String answer = in.hasNextLine() ? in.nextLine().strip().toLowerCase(Locale.ROOT) : "";
                if (!answer.equals("y") && !answer.equals("yes")) {
                    System.out.println("Not approved. The draft is still there.");
                    return 1;
                }
            }
            if (!store.draft().equals(draft)) {
                throw new IllegalArgumentException("The draft changed in the meantime. Look at it again.");
            }
            store.approve();
            System.out.println("Approved, and committed as " + Store.APPROVED + ".");
            return 0;
        } catch (Exception e) {
            System.err.println(Problems.explain(e));
            return 1;
        }
    }
}
