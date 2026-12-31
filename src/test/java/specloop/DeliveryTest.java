package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;
import static specloop.model.ScriptedModel.lastResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import specloop.change.Git;
import specloop.delivery.Build;
import specloop.epic.Delivery;
import specloop.epic.Delivery.Outcome;
import specloop.epic.Epic;
import specloop.epic.GitHub;
import specloop.epic.Part;
import specloop.epic.Progress.State;
import specloop.epic.Repository;
import specloop.model.Provider;
import specloop.requirements.Store;
import specloop.runs.Runs;
import specloop.runs.Start;
import specloop.runs.Steps;

/** The person decides on every merge, and nothing they wrote is lost or overwritten. */
@DisabledOnOs(OS.WINDOWS)
class DeliveryTest {

    @TempDir Path home;
    Epic epic;
    Runs runs;
    RoleScripts scripts;
    FakeGitHub gitHub = new FakeGitHub();
    List<String> said = Collections.synchronizedList(new ArrayList<>());
    String test = "true";

    /** Keeps pull requests in memory. The branches are real, in a repository next to the clone. */
    final class FakeGitHub implements GitHub {
        final List<Pull> pulls = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        final List<Boolean> drafts = new ArrayList<>();
        final List<String> branches = new ArrayList<>();
        final List<Comment> comments = new ArrayList<>();
        final List<String> replies = new ArrayList<>();
        boolean down;

        @Override
        public void checkAccess(Repository repository) {}

        @Override
        public synchronized Pull find(Repository repository, String branch) {
            int i = branches.indexOf(branch);
            return i < 0 ? null : pulls.get(i);
        }

        @Override
        public synchronized Pull open(Repository repository, String branch, String title, String text, boolean draft)
                throws IOException {
            if (down) {
                throw new Problem("Down");
            }
            assertTrue(server(repository.name()).succeeds("rev-parse", "--verify", "refs/heads/" + branch));
            pulls.add(new Pull(pulls.size() + 1, "url/" + (pulls.size() + 1), false, false, false));
            branches.add(branch);
            texts.add(text);
            drafts.add(draft);
            return pulls.getLast();
        }

        @Override
        public Pull look(Repository repository, int number) {
            var pull = pulls.get(number - 1);
            var server = server(repository.name());
            // As on GitHub, a person sees whether it can be merged.
            return new Pull(number, pull.url(), pull.closed(), pull.merged(), !pull.closed() && !server.succeeds(
                    "merge-tree", "--write-tree", "main", branches.get(number - 1)));
        }

        @Override
        public List<Comment> comments(Repository repository, int number) {
            return List.copyOf(comments);
        }

        @Override
        public void reply(Repository repository, int number, String text) {
            replies.add(text);
        }

        void close(int number, boolean merge) {
            pulls.set(number - 1, new Pull(number, pulls.get(number - 1).url(), true, merge, false));
        }
    }

    /** Every build has a real log, so that it can be continued. */
    final class Builds implements Delivery.Builds {
        int number;

        @Override
        public String create(Build.Job job, Repository repository, String title) throws IOException {
            String id = String.valueOf(++number);
            runs.create(id, new Start(Start.Command.PART, job.root().toString(), job.from() == null ? "" : job.comment(),
                    Provider.GEMINI, "m", false, test, 1, "specloop/" + id, job.base(), job.from())).close();
            return id;
        }

        @Override
        public void work(String run, Part part, Build.Context context, Delivery.Then then) throws IOException {
            try (var log = runs.reopen(run)) {
                var start = log.start();
                var job = new Build.Job(Path.of(start.folder()), start.base(), start.branch(), start.from(), start.task());
                then.accept(job, new Build(new Steps(log, scripts::agent, 1, n -> {}), test, Duration.ofSeconds(20),
                        q -> true, context).run(job));
                log.end(true, "");
            }
        }

        @Override
        public boolean hasWritten(String run) throws IOException {
            return runs.get(run).hasWritten();
        }
    }

    final Builds builds = new Builds();

    @BeforeEach
    void setUp() throws IOException {
        repository("api");
        repository("web");
        epic = Epic.create(home.resolve("My epic"), Epic.check(List.of(new Epic.Choice(home.resolve("api"), "true"),
                new Epic.Choice(home.resolve("web"), "true"))), "Reset passwords");
        EpicTest.identify(new Git(epic.root()));
        EpicTest.approve(epic.root(), "## Reset\n\n- A mail is sent\n");
        plan("""
                ## PART-1: Send the mail

                Repository: api
                Fulfils: REQ-001.1

                Use the mailer.

                - POST /reset answers 202

                ## PART-2: Add the form

                Repository: web
                Fulfils: REQ-001.1
                After: PART-1

                - The form sends POST /reset
                """);
        runs = new Runs(new MockEnvironment().withProperty("specloop.home", home.resolve("runs").toString()));
        scripts = new RoleScripts(home.resolve("roles"));
    }

    void plan(String text) throws IOException {
        Files.writeString(epic.root().resolve(Epic.PLAN), text);
    }

    void repository(String name) throws IOException {
        Path server = Files.createDirectories(home.resolve("server").resolve(name));
        new Git(server).run("init", "--quiet", "--bare", "--initial-branch=main");
        new Git(home).run("clone", "--quiet", server.toString(), name);
        var git = new Git(home.resolve(name));
        EpicTest.identify(git);
        git.run("checkout", "--quiet", "-B", "main");
        write(git, name, "Main.java", "class Main {}");
        git.run("push", "--quiet", "origin", "main");
    }

    void write(Git git, String name, String file, String content) throws IOException {
        Files.writeString(home.resolve(name).resolve(file), content);
        git.run("add", "--all");
        git.run("commit", "--quiet", "--message", "Change " + file);
    }

    Git server(String name) {
        return new Git(home.resolve("server").resolve(name));
    }

    /** Merges the open pull request, as the person would do on the website. */
    void merge(String name) {
        merge(name, gitHub.pulls.size());
    }

    void merge(String name, int number) {
        String branch = gitHub.branches.get(number - 1);
        assertTrue(server(name).succeeds("merge-base", "--is-ancestor", "main", branch));
        server(name).run("update-ref", "refs/heads/main", "refs/heads/" + branch);
        gitHub.close(number, true);
    }

    Outcome run() throws IOException {
        return new Delivery(epic, builds, gitHub, 3, said::add).run(null);
    }

    State state(String part) throws IOException {
        var entry = epic.progress().of(part);
        return entry == null ? null : entry.state();
    }

    @Test
    void opensTheNextPullRequestOnlyAfterTheMerge() throws IOException {
        var api = new Git(home.resolve("api"));
        api.run("checkout", "--quiet", "-b", "my-work");
        Files.writeString(home.resolve("api/Main.java"), "not committed");
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1"));

        assertEquals(Outcome.WAITING, run());
        assertEquals(List.of("specloop/My-epic-part-1"), gitHub.branches);
        assertFalse(gitHub.drafts.getFirst());
        assertTrue(gitHub.texts.getFirst().contains("- POST /reset answers 202"));
        assertTrue(server("api").run("show", "specloop/My-epic-part-1:requirements.md")
                .contains("REQ-001.1: POST /reset answers 202"));
        assertEquals(Outcome.WAITING, run()); // Nothing new, so nothing happens.
        assertEquals(1, builds.number);

        merge("api");
        scripts.developer(List.of(c -> callTool("search_other_files", "{\"text\":\"reset\"}"), c -> {
            assertTrue(lastResult(c).contains("api/requirements.md"), lastResult(c)); // What was just merged.
            return callTool("write_file", "{\"path\":\"web-test.txt\",\"content\":\"REQ-001.1\"}");
        }, c -> answer("Done")));
        assertEquals(Outcome.WAITING, run());
        assertEquals(State.MERGED, state("PART-1"));
        assertEquals("specloop/My-epic-part-2", gitHub.branches.getLast());

        merge("web");
        assertEquals(Outcome.DONE, run());

        // The person's own files and branches are as before.
        assertEquals("not committed", Files.readString(home.resolve("api/Main.java")));
        assertEquals("main\nmy-work", api.run("branch", "--format=%(refname:short)"));
        assertEquals(1, api.run("worktree", "list").lines().count());
    }

    @Test
    void doesWhatCommentsSayAndKeepsCommitsOfThePerson() throws IOException {
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1"));
        run();
        var api = new Git(home.resolve("api"));
        api.run("fetch", "--quiet");
        api.run("checkout", "--quiet", gitHub.branches.getFirst());
        write(api, "api", "Mine.java", "class Mine {}");
        api.run("push", "--quiet", "origin", "HEAD");
        gitHub.comments.add(new GitHub.Comment("c1", "ada", "Main.java:1", "Rename this"));
        gitHub.comments.add(new GitHub.Comment("c2", "ada", "", "Note: we talk about it later"));

        scripts.developer(BuildTest.writes("Main.java", "class Renamed {}"));
        assertEquals(Outcome.WAITING, run());
        assertTrue(scripts.asked("says: [Main.java:1] Rename this"));
        assertFalse(scripts.asked("we talk about it later"));
        assertEquals("Mine.java\nMain.java\napi-test.txt\nrequirements.md".lines().sorted().toList(),
                server("api").run("ls-tree", "--name-only", gitHub.branches.getFirst()).lines().sorted().toList());
        assertEquals("class Renamed {}", server("api").run("show", gitHub.branches.getFirst() + ":Main.java"));
        assertEquals(1, gitHub.replies.size());
        assertEquals(1, gitHub.pulls.size());

        run();
        assertEquals(2, builds.number); // Each comment is done once.
    }

    @Test
    void mergesWhatThePersonPushedWhileTheAgentWorked() throws IOException {
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1"));
        run();
        var api = new Git(home.resolve("api"));
        api.run("fetch", "--quiet");
        api.run("checkout", "--quiet", gitHub.branches.getFirst());
        gitHub.comments.add(new GitHub.Comment("c1", "ada", "", "Rename it"));
        scripts.developer(List.of(c -> {
            try {
                write(api, "api", "Mine.java", "class Mine {}");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            api.run("push", "--quiet", "origin", "HEAD");
            return callTool("write_file", "{\"path\":\"Main.java\",\"content\":\"class Renamed {}\"}");
        }, c -> answer("Done")));
        run();
        String branch = gitHub.branches.getFirst();
        assertEquals("class Renamed {}", server("api").run("show", branch + ":Main.java"));
        assertEquals("class Mine {}", server("api").run("show", branch + ":Mine.java"));
    }

    @Test
    void goesOnWhenGitHubWasDown() throws IOException {
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1"));
        gitHub.down = true;
        assertThrows(GitHub.Problem.class, this::run);
        assertEquals(State.BUILDING, state("PART-1"));
        gitHub.down = false;
        assertEquals(Outcome.WAITING, run()); // Without a second script: no agent works again.
        assertEquals(State.OPEN, state("PART-1"));
        assertEquals(1, builds.number);
    }

    @Test
    void asksForHelpWithADraft() throws IOException {
        test = "false";
        for (int i = 0; i < 4; i++) {
            scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1 " + i));
        }
        run();
        assertTrue(gitHub.drafts.getFirst());
        assertTrue(gitHub.texts.getFirst().contains("**Not ready.**"));
        assertTrue(said.getLast().startsWith("NOT ready"));
    }

    @Test
    void beginsAgainAfterItWasTurnedDown() throws IOException {
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1"));
        run();
        gitHub.close(1, false);
        assertTrue(assertThrows(IllegalArgumentException.class, this::run).getMessage().contains("closed without a merge"));
        assertNull(state("PART-1"));
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1 again"));
        run();
        assertEquals("specloop/My-epic-part-1-2", gitHub.branches.getLast());
    }

    @Test
    void canTryAgainAfterItCouldNotStart() throws IOException {
        var api = new Git(home.resolve("api"));
        write(api, "api", "old-test.txt", "x");
        api.run("push", "--quiet", "origin", "main");
        test = "false";
        assertTrue(assertThrows(IllegalArgumentException.class, this::run).getMessage().contains("already fail"));
        assertNull(state("PART-1"));
        test = "true";
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1"));
        assertEquals(Outcome.WAITING, run());
    }

    @Test
    void doesNotCallNothingAPullRequest() throws IOException {
        assertTrue(assertThrows(IllegalArgumentException.class, this::run).getMessage().contains("changed nothing"));
        assertEquals(List.of(), gitHub.pulls);
        assertNull(state("PART-1"));
    }

    @Test
    void startedPartsStayAndOthersCanChange() throws IOException {
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1"));
        run();
        String text = epic.plan().write();
        plan(text.replace("Add the form", "Add a page"));
        assertEquals(List.of(), epic.plan().problems(epic));
        plan(text.replace("Use the mailer.", "Use another."));
        assertTrue(epic.plan().problems(epic).getFirst().contains("was started with another text"));
        plan(text.substring(text.indexOf("## PART-2")));
        assertTrue(epic.plan().problems(epic).toString().contains("PART-1 (Send the mail) was started already"));
    }

    /** Three parts of the same repository. The first two are independent, and the third needs the first. */
    void planThree() throws IOException {
        plan("""
                ## PART-1: One

                Repository: api
                Fulfils: REQ-001.1

                - Does one

                ## PART-2: Two

                Repository: api
                Fulfils: REQ-001.1

                - Does two

                ## PART-3: Three

                Repository: api
                Fulfils: REQ-001.1
                After: PART-1

                - Does three
                """);
    }

    /** Writes a test for whatever points are in the requirements that it gets, into a file of its own. */
    void developFor(CountDownLatch together) {
        scripts.developer(List.of(c -> {
            together.countDown();
            try {
                assertTrue(together.await(20, TimeUnit.SECONDS), "They do not work at the same time.");
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            String task = c.get(1).getText();
            var ids = Pattern.compile("(?m)^- (REQ-\\d+\\.\\d+): Does (\\w+)").matcher(task).results()
                    .toList();
            var last = ids.getLast();
            return callTool("write_file", "{\"path\":\"" + last.group(2) + "-test.txt\",\"content\":\""
                    + last.group(1) + "\"}");
        }, c -> answer("Done")));
    }

    @Test
    void buildsIndependentPartsAtTheSameTimeAndTheOthersAsSoonAsPossible() throws IOException {
        planThree();
        var together = new CountDownLatch(2);
        developFor(together);
        developFor(together);
        assertEquals(Outcome.WAITING, run());
        assertEquals(2, gitHub.pulls.size());
        assertNull(state("PART-3"));
        assertEquals(List.of("REQ-001", "REQ-002"),
                epic.progress().all().stream().map(e -> e.requirement()).toList());
        assertTrue(scripts.asked("Others are building this at the same time"));

        // The first one is merged. That is enough for the third, and the second is brought up to date by itself.
        int first = gitHub.branches.indexOf("specloop/My-epic-part-1") + 1;
        int second = 3 - first;
        merge("api", first);
        developFor(new CountDownLatch(1));
        int asked = scripts.conversations.size();
        assertEquals(Outcome.WAITING, run());
        assertEquals(State.OPEN, state("PART-3"));
        assertEquals(1, gitHub.replies.size());
        assertEquals(4, scripts.conversations.size() - asked); // All for the third: nobody reviewed the second again.
        String branch = gitHub.branches.get(second - 1);
        assertEquals("REQ-001.1: Does one\nREQ-002.1: Does two", points("api", branch));
        assertEquals("REQ-001.1: Does one\nREQ-003.1: Does three", points("api", gitHub.branches.getLast()));

        merge("api", second);
        run();
        merge("api", 3);
        assertEquals(Outcome.DONE, run());
        assertEquals("REQ-001.1: Does one\nREQ-002.1: Does two\nREQ-003.1: Does three", points("api", "main"));
        assertEquals(1, new Git(home.resolve("api")).run("worktree", "list").lines().count());
        assertEquals("main", new Git(home.resolve("api")).run("branch", "--format=%(refname:short)"));
    }

    String points(String name, String branch) {
        return String.join("\n", server(name).run("show", branch + ":requirements.md").lines()
                .filter(line -> line.startsWith("- ")).map(line -> line.substring(2)).toList());
    }

    @Test
    void aDeveloperSolvesConflictsInTheCode() throws IOException {
        planThree();
        plan(epic.plan().write().replaceFirst("(?s)## PART-3.*", ""));
        for (int i = 0; i < 2; i++) {
            scripts.developer(List.of(c -> {
                String id = c.get(1).getText().contains("REQ-002.1: ") ? "REQ-002.1" : "REQ-001.1";
                return callTool("write_file", "{\"path\":\"api-test.txt\",\"content\":\"" + id + "\"}");
            }, c -> answer("Done")));
        }
        run();
        int first = gitHub.branches.indexOf("specloop/My-epic-part-1") + 1;
        merge("api", first);
        // The first attempt leaves a marker behind, and that is noticed.
        scripts.developer(BuildTest.writes("api-test.txt", "<<<<<<< HEAD\nREQ-001.1 REQ-002.1"));
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1 REQ-002.1"));
        run();
        assertTrue(scripts.asked("remove the markers: api-test.txt"));
        assertTrue(scripts.asked("There are still conflict markers, such as <<<<<<<, in: api-test.txt"));
        assertEquals("REQ-001.1 REQ-002.1", server("api").run("show", gitHub.branches.get(2 - first) + ":api-test.txt"));
        merge("api", 3 - first);
        assertEquals(Outcome.DONE, run());
    }

    @Test
    void finishesTheOthersWhenOneFails() throws IOException {
        planThree();
        developFor(new CountDownLatch(1)); // The other one has no script, so it writes nothing.
        assertThrows(IllegalArgumentException.class, this::run);
        assertEquals(1, gitHub.pulls.size());
        assertEquals(1, epic.progress().all().size());
    }

    @Test
    void waitsAndGoesOnByItself() throws IOException {
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.1"));
        scripts.developer(BuildTest.writes("web-test.txt", "REQ-001.1"));
        var outcome = new Delivery(epic, builds, gitHub, 3, text -> {
            said.add(text);
            if (text.startsWith("Waiting for you")) {
                merge(gitHub.pulls.size() == 1 ? "api" : "web");
            }
        }).run(Duration.ofMillis(20));
        assertEquals(Outcome.DONE, outcome);
        assertEquals(2, gitHub.pulls.size());
    }

    @Test
    void replacedPointsLeaveTheRequirements() throws IOException {
        var api = new Git(home.resolve("api"));
        EpicTest.approve(home.resolve("api"), "## Old\n\n- Goes away\n- Stays\n");
        api.run("push", "--quiet", "origin", "main");
        api.run("remote", "set-head", "origin", "--auto");
        plan(epic.plan().write().replaceFirst("Fulfils: REQ-001.1", "Fulfils: REQ-001.1\nReplaces: REQ-001.1"));
        scripts.developer(BuildTest.writes("api-test.txt", "REQ-001.2 REQ-002.1"));
        run();
        merge("api");
        api.run("fetch", "--quiet");
        var now = new Store(home.resolve("api")).approvedAt("origin/main");
        assertEquals(List.of("REQ-001.2: Stays", "REQ-002.1: POST /reset answers 202"), now.all().stream()
                .flatMap(r -> r.criteria().stream()).map(c -> c.id() + ": " + c.text()).toList());
        scripts.developer(BuildTest.writes("web-test.txt", "REQ-001.1"));
        run(); // The replaced point is gone by now, and that is no problem of the plan.
        assertEquals(State.OPEN, state("PART-2"));
    }
}
