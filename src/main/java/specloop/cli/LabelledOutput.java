package specloop.cli;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/** Puts a label in front of every line, so that the output of several agents can share one terminal. */
final class LabelledOutput extends OutputStream {

    private final PrintStream out;
    private final String label;
    private final ByteArrayOutputStream line = new ByteArrayOutputStream();

    private LabelledOutput(PrintStream out, String label) {
        this.out = out;
        this.label = label;
    }

    static PrintStream of(PrintStream out, String label) {
        return new PrintStream(new LabelledOutput(out, label), false, StandardCharsets.UTF_8);
    }

    /** Whole lines only, or two agents would write into each other's. Empty ones are left out. */
    @Override
    public void write(int b) {
        if (b != '\n') {
            line.write(b);
            return;
        }
        String text = line.toString(StandardCharsets.UTF_8).stripTrailing();
        line.reset();
        if (!text.isEmpty()) {
            out.println(label + text);
        }
    }
}
