package specloop.model;

import java.util.List;

/**
 * A language model. It has no memory: every call sends the whole conversation again, and the only
 * thing that comes back is a {@link Reply}.
 */
public interface Model {

    Reply send(String instructions, List<Message> conversation, List<ToolSpec> tools);
}
