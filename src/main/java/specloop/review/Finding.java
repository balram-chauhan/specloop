package specloop.review;

import org.springframework.ai.tool.annotation.ToolParam;

/** A problem that a reviewer reports. */
public record Finding(
        @ToolParam(description = "Relative to the project.") String file,
        @ToolParam(description = "The line where the problem is, in the file as it is now.") int line,
        @ToolParam(description = "What is wrong, in one or two sentences.") String problem,
        @ToolParam(description = "A concrete case: what someone does, what happens, what should happen. "
                + "For a test: a wrong version of the code that it would still accept.")
        String example,
        @ToolParam(description = "true if people would be worse off if this was merged, or if a requirement "
                + "seems tested but is not. false if it would only be nicer to change it.")
        boolean mustFix) {}
