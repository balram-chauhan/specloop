package specloop.epic;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import specloop.change.Git;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Talks to GitHub through its own command line tool, gh. The person signs in there, so we never see a key. */
public final class GhCommand implements GitHub {

    /** On everything that specloop writes. It uses the person's account, so the name does not tell. */
    static final String MARK = "<!-- specloop -->";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern ADDRESS =
            Pattern.compile("(?:https?://(?:[^@/]+@)?|ssh://(?:[^@/]+@)?|[^@/:]+@)([^:/]+)(?::\\d+)?[:/](.+?)(?:\\.git)?/?");
    /** What GitHub calls the owner, members of the organization, and people who were invited. */
    private static final Set<String> TRUSTED = Set.of("OWNER", "MEMBER", "COLLABORATOR");
    private static final int PAGE = 100;

    /** @param name with its owner, such as ada/shop */
    record Address(String host, String name) {

        static Address parse(String remote) {
            var parts = ADDRESS.matcher(remote);
            if (!parts.matches() || !parts.group(2).matches("[^/]+/[^/]+")) {
                throw new IllegalArgumentException("This does not look like a repository on GitHub: " + remote);
            }
            return new Address(parts.group(1), parts.group(2));
        }
    }

    private static Address address(Repository repository) {
        return Address.parse(new Git(repository.path()).run("remote", "get-url", Repository.REMOTE));
    }

    @Override
    public void checkAccess(Repository repository) throws IOException {
        if (!call(address(repository), "GET", "", null).path("permissions").path("push").asBoolean(false)) {
            throw new Problem("You are signed in to gh, but may not push to " + repository.name() + ".");
        }
    }

    @Override
    public Pull find(Repository repository, String branch) throws IOException {
        var address = address(repository);
        String owner = address.name().substring(0, address.name().indexOf('/'));
        for (JsonNode pull : call(address, "GET", "/pulls?state=all&head=" + owner + ":" + branch, null)) {
            return pull(pull); // The newest comes first.
        }
        return null;
    }

    @Override
    public Pull open(Repository repository, String branch, String title, String text, boolean draft)
            throws IOException {
        var fields = new LinkedHashMap<String, Object>(Map.of("head", branch, "title", title,
                "base", repository.mainBranch(), "body", text + "\n\n" + MARK));
        if (draft) {
            try {
                fields.put("draft", true);
                return pull(call(address(repository), "POST", "/pulls", fields));
            } catch (Problem e) {
                if (!e.getMessage().toLowerCase().contains("draft")) {
                    throw e;
                }
                fields.remove("draft"); // Not every plan of GitHub has drafts.
                fields.put("title", "[NOT READY] " + title);
            }
        }
        return pull(call(address(repository), "POST", "/pulls", fields));
    }

    @Override
    public Pull look(Repository repository, int number) throws IOException {
        return pull(call(address(repository), "GET", "/pulls/" + number, null));
    }

    private static Pull pull(JsonNode pull) {
        // Lists leave out "merged", but always have the time.
        return new Pull(pull.path("number").asInt(), pull.path("html_url").asString(""),
                pull.path("state").asString("").equals("closed"), !pull.path("merged_at").isNull()
                        && !pull.path("merged_at").isMissingNode(),
                // Missing or null as long as GitHub has not worked it out.
                pull.path("mergeable").isBoolean() && !pull.path("mergeable").asBoolean());
    }

    @Override
    public List<Comment> comments(Repository repository, int number) throws IOException {
        var address = address(repository);
        var comments = new ArrayList<Comment>();
        read(address, "/issues/" + number + "/comments", "c", comments);
        read(address, "/pulls/" + number + "/reviews", "r", comments);
        read(address, "/pulls/" + number + "/comments", "l", comments);
        return comments;
    }

    /** @param kind goes before the id, because the three kinds are counted apart */
    private void read(Address address, String path, String kind, List<Comment> comments) throws IOException {
        JsonNode page;
        for (int number = 1; ; number++) {
            page = call(address, "GET", path + "?per_page=" + PAGE + "&page=" + number, null);
            page.forEach(comment -> add(comment, kind, comments));
            if (page.size() < PAGE) {
                return;
            }
        }
    }

    static void add(JsonNode comment, String kind, List<Comment> comments) {
        String text = comment.path("body").asString("").strip();
        String state = comment.path("state").asString("");
        if (text.isEmpty() || text.contains(MARK) || state.equals("APPROVED") || state.equals("PENDING")
                || comment.path("user").path("type").asString("").equals("Bot")
                || !TRUSTED.contains(comment.path("author_association").asString(""))) {
            return;
        }
        String file = comment.path("path").asString("");
        int line = comment.path("line").asInt(comment.path("original_line").asInt(0));
        comments.add(new Comment(kind + comment.path("id").asLong(), comment.path("user").path("login").asString(""),
                line == 0 ? file : file + ":" + line, text));
    }

    @Override
    public void reply(Repository repository, int number, String text) throws IOException {
        call(address(repository), "POST", "/issues/" + number + "/comments", Map.of("body", text + "\n\n" + MARK));
    }

    private static JsonNode call(Address address, String method, String path, Map<String, Object> fields)
            throws IOException {
        var command = new ArrayList<>(List.of("gh", "api", "--hostname", address.host(), "--method", method,
                "repos/" + address.name() + path));
        if (fields != null) {
            command.addAll(List.of("--input", "-"));
        }
        // Problems go to a file, so that they do not mix with the answer.
        Path problems = Files.createTempFile("specloop-", ".log");
        try {
            Process process;
            try {
                process = new ProcessBuilder(command).redirectError(problems.toFile()).start();
            } catch (IOException e) {
                throw new Problem("The GitHub command line tool, gh, is needed for this. Install it from "
                        + "https://cli.github.com and run: gh auth login");
            }
            try (var in = process.getOutputStream()) {
                if (fields != null) {
                    in.write(JSON.writeValueAsBytes(fields));
                }
            }
            String answer = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.waitFor() != 0) {
                throw new Problem("GitHub said no to " + method + " for " + address.name() + path + ": "
                        + (Files.readString(problems) + " " + answer).strip());
            }
            return JSON.readTree(answer);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Problem("gh was interrupted.");
        } catch (JacksonException e) {
            throw new Problem("GitHub gave an answer that could not be read.");
        } finally {
            Files.deleteIfExists(problems);
        }
    }
}
