import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The web server calls this with the name from the address, as in /notes?name=shopping.txt */
class Notes {

    private final Path folder;

    Notes(Path folder) {
        this.folder = folder;
    }

    String read(String name) throws IOException {
        return Files.readString(folder.resolve(name));
    }
}
