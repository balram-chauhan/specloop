package specloop;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import picocli.CommandLine;
import specloop.cli.RootCommand;

@SpringBootApplication
public class Specloop {

    public static void main(String[] args) {
        // The arguments go to picocli, not to Spring, which would read --model as a setting.
        try (var context = SpringApplication.run(Specloop.class)) {
            // Lets Spring create the commands, so that they can ask for other parts by constructor.
            var beans = context.getAutowireCapableBeanFactory();
            var commandLine = new CommandLine(RootCommand.class, new CommandLine.IFactory() {
                @Override
                public <K> K create(Class<K> type) throws Exception {
                    return type.getPackageName().startsWith("specloop")
                            ? beans.createBean(type)
                            : CommandLine.defaultFactory().create(type);
                }
            });
            int code = commandLine.setCaseInsensitiveEnumValuesAllowed(true).execute(args);
            context.close();
            System.exit(code);
        }
    }
}
