package specloop.tools;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The one folder an agent may work in. Every tool gets its paths from here, so the rules about what
 * is off limits are written once.
 *
 * <p>The rules matter even for reading: whatever a tool returns is sent to the model's provider.
 */
public final class Workspace {

    /** Folders with nothing useful to read, or with private settings in them. */
    private static final Set<String> SKIPPED_FOLDERS =
            Set.of(".git", ".idea", ".gradle", "node_modules", "target", "build");

    private final Path root;

    public Workspace(Path folder) throws IOException {
        this.root = folder.toRealPath();
        if (!Files.isDirectory(root)) {
            throw new IOException(folder + " is not a folder");
        }
    }

    /** Turns a path from the model into a real one, or refuses it. */
    public Path resolve(String path) {
        Path real;
        try {
            // toRealPath follows "..", and links that lead somewhere else, before we check.
            real = root.resolve(path).toRealPath();
        } catch (IOException | InvalidPathException e) {
            throw new ToolException("There is no file or folder called " + path + ".");
        }
        return check(real, path);
    }

    /** Like {@link #resolve}, for a file that may not exist yet. */
    public Path resolveForWriting(String path) {
        Path wanted;
        try {
            wanted = root.resolve(path).normalize();
        } catch (InvalidPathException e) {
            throw new ToolException(path + " is not a valid path.");
        }
        check(wanted, path);
        if (Files.exists(wanted, LinkOption.NOFOLLOW_LINKS)) {
            Path real = resolve(path);
            if (!Files.isRegularFile(real)) {
                throw new ToolException(path + " is not a file.");
            }
            return real;
        }
        // The file is new, but a folder above it could be a link that leads outside.
        Path parent = wanted.getParent();
        while (!Files.exists(parent, LinkOption.NOFOLLOW_LINKS)) {
            parent = parent.getParent();
        }
        try {
            Path realParent = parent.toRealPath();
            if (!Files.isDirectory(realParent)) {
                throw new ToolException(display(parent) + " is a file, not a folder.");
            }
            return check(realParent.resolve(parent.relativize(wanted)), path);
        } catch (IOException e) {
            throw new ToolException(path + " cannot be written.");
        }
    }

    private Path check(Path real, String path) {
        if (!real.startsWith(root)) {
            throw new ToolException(path + " is outside the project folder, which is not allowed.");
        }
        for (Path part : root.relativize(real)) {
            if (isOffLimits(part.toString())) {
                throw new ToolException(path + " is off limits.");
            }
        }
        return real;
    }

    /** Every readable file under a folder, in a stable order. */
    public List<Path> filesUnder(Path folder) {
        var files = new ArrayList<Path>();
        try {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
                    return !dir.equals(folder) && isOffLimits(dir.getFileName().toString())
                            ? FileVisitResult.SKIP_SUBTREE
                            : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    // Links are not regular files here, so they are left out.
                    if (attributes.isRegularFile() && !isOffLimits(file.getFileName().toString())) {
                        files.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new ToolException("Could not list " + display(folder) + ".");
        }
        files.sort(null);
        return files;
    }

    /** The path as the model should see it: relative to the project, with forward slashes. */
    public String display(Path path) {
        String relative = root.relativize(path).toString().replace('\\', '/');
        return relative.isEmpty() ? "." : relative;
    }

    /** Whether an agent may see a file, judged by its path in the project alone. */
    public static boolean mayBeRead(String path) {
        return Stream.of(path.split("/")).noneMatch(Workspace::isOffLimits);
    }

    private static boolean isOffLimits(String name) {
        String lower = name.toLowerCase(Locale.ROOT); // macOS treats .ENV and .env as one file.
        return SKIPPED_FOLDERS.contains(lower)
                || lower.equals(".env")
                || (lower.startsWith(".env.") && !lower.equals(".env.example"))
                || lower.startsWith("id_rsa")
                || lower.startsWith("id_ed25519")
                || lower.endsWith(".pem")
                || lower.endsWith(".key")
                || lower.endsWith(".p12")
                || lower.endsWith(".jks");
    }
}
