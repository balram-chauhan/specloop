package specloop.cli;

import java.io.PrintStream;
import java.util.Locale;
import java.util.Scanner;
import specloop.tools.Approver;

/** Asks in the terminal. No answer, as in a script without a person, means no. */
final class ConsoleApprover implements Approver {

    private final Scanner in;
    private final PrintStream out;
    private boolean always;

    ConsoleApprover(Scanner in, PrintStream out, boolean always) {
        this.in = in;
        this.out = out;
        this.always = always;
    }

    @Override
    public boolean allows(String question) {
        if (always) {
            return true;
        }
        out.printf("%n%s%nIt may run code that the agent wrote, with your access. "
                + "Allow? [y]es, [a]lways in this run, [N]o: ", question);
        out.flush();
        String answer = in.hasNextLine() ? in.nextLine().strip().toLowerCase(Locale.ROOT) : "";
        always = answer.equals("a") || answer.equals("always");
        return always || answer.equals("y") || answer.equals("yes");
    }
}
