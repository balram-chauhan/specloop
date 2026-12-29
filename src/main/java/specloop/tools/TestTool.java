package specloop.tools;

import org.springframework.ai.tool.annotation.Tool;

/**
 * Runs the project's tests. The model can start them, but it cannot choose the command: that comes
 * from the person. A tool that runs any command would undo every rule in {@link Workspace}.
 *
 * <p>The tests can still contain code that the model wrote, which is why the person is asked first.
 */
public final class TestTool {

    private final CommandRunner runner;
    private final String command;
    private final Approver approver;

    public TestTool(CommandRunner runner, String command, Approver approver) {
        this.runner = runner;
        this.command = command;
        this.approver = approver;
    }

    @Tool(name = "run_tests", resultConverter = PlainText.class,
            description = "Runs the project's tests and shows the end of what they print.")
    public String runTests() {
        var result = run();
        return (result.passed() ? "The tests passed.\n" : "The tests failed.\n") + result.output();
    }

    /** Also used by the harness, which checks the final result itself. */
    public CommandRunner.Result run() {
        if (!approver.allows("The agent wants to run: " + command)) {
            throw new ToolException("The person did not allow the tests to run. Do not ask again.");
        }
        return runner.run(command);
    }
}
