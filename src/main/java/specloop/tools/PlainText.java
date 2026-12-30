package specloop.tools;

import java.lang.reflect.Type;
import org.springframework.ai.tool.execution.ToolCallResultConverter;

/**
 * Hands a tool's text to the model as it is. By default Spring AI turns it into JSON, which puts
 * quotes round it and writes every line break as \n. That is harder to read and costs more tokens.
 */
public final class PlainText implements ToolCallResultConverter {

    @Override
    public String convert(Object result, Type returnType) {
        return String.valueOf(result);
    }
}
