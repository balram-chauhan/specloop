package specloop.epic;

import java.io.IOException;
import java.util.List;

/** The little that an epic needs from GitHub. Nothing here can approve or merge. */
public interface GitHub {

    /**
     * @param merged if not, a closed one was turned down
     * @param conflict it cannot be merged, because the main branch changed the same lines
     */
    record Pull(int number, String url, boolean closed, boolean merged, boolean conflict) {}

    /**
     * What a person wrote on a pull request.
     *
     * @param about the file and line, or an empty text
     */
    record Comment(String id, String author, String about, String text) {}

    /** GitHub could not be reached, or said no. */
    final class Problem extends IOException {
        public Problem(String message) {
            super(message);
        }
    }

    /** Fails if this person cannot push to the repository there. */
    void checkAccess(Repository repository) throws IOException;

    /** The newest pull request from this branch, or null. */
    Pull find(Repository repository, String branch) throws IOException;

    /** @param draft a person sees at once that it is not ready */
    Pull open(Repository repository, String branch, String title, String text, boolean draft) throws IOException;

    Pull look(Repository repository, int number) throws IOException;

    /** Only from people who belong to the repository, because an agent will do what they say. */
    List<Comment> comments(Repository repository, int number) throws IOException;

    void reply(Repository repository, int number, String text) throws IOException;
}
