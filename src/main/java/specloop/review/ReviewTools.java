package specloop.review;

import java.util.ArrayList;
import java.util.List;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import specloop.review.Judged.Verdict;
import specloop.runs.Answer;
import specloop.tools.PlainText;
import specloop.tools.ToolException;
import specloop.tools.Workspace;

/** How reviewers and the verifier hand in their results. */
final class ReviewTools {

    private ReviewTools() {}

    record Findings(List<Finding> all) {}

    record Verdicts(List<OneVerdict> all) {}

    record OneVerdict(
            @ToolParam(description = "The number of the finding.") int number,
            Verdict verdict,
            @ToolParam(description = "What you did to find out, and what you saw.") String reason) {}

    static final class Report {

        private final Workspace workspace;
        private final Answer<Findings> answer;

        Report(Workspace workspace, Answer<Findings> answer) {
            this.workspace = workspace;
            this.answer = answer;
        }

        @Tool(name = "report_findings", resultConverter = PlainText.class,
                description = "Hands in all problems you found. Use it once, also if there are none.")
        public String report(@ToolParam(description = "Empty if all is well.") List<Finding> findings) {
            var all = new ArrayList<Finding>();
            for (Finding f : findings == null ? List.<Finding>of() : findings) {
                if (f.file() == null || f.problem() == null || f.problem().isBlank() || f.example() == null) {
                    throw new ToolException("Every finding needs a file, a problem and an example.");
                }
                // Refuses a file that does not exist, which is a sign that the finding is made up.
                String name = workspace.display(workspace.resolve(f.file()));
                all.add(new Finding(name, f.line(), f.problem().strip(), f.example().strip(), f.mustFix()));
            }
            answer.set(new Findings(all));
            return "Handed in " + all.size() + ".";
        }
    }

    static final class Judge {

        private final int count;
        private final Answer<Verdicts> answer;

        Judge(int count, Answer<Verdicts> answer) {
            this.count = count;
            this.answer = answer;
        }

        @Tool(name = "report_verdicts", resultConverter = PlainText.class,
                description = "Hands in your verdict on every finding. Use it once, at the end.")
        public String judge(List<OneVerdict> verdicts) {
            var open = new ArrayList<Integer>();
            for (int i = 1; i <= count; i++) {
                int number = i;
                if (verdicts == null || verdicts.stream()
                        .filter(v -> v.number() == number && v.verdict() != null).count() != 1) {
                    open.add(i);
                }
            }
            if (!open.isEmpty()) {
                throw new ToolException("Give exactly one verdict for each of these findings: " + open);
            }
            answer.set(new Verdicts(verdicts));
            return "Handed in.";
        }
    }
}
