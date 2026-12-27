package specloop.tools;

import specloop.model.ToolSpec;

/** Something the model may ask us to do. */
public interface Tool {

    ToolSpec spec();

    /**
     * Does the work and returns text for the model to read.
     *
     * @throws ToolException if it cannot be done. The message is shown to the model.
     */
    String run(ToolInput input) throws ToolException;
}
