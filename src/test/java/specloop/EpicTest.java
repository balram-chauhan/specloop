package specloop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static specloop.model.ScriptedModel.answer;
import static specloop.model.ScriptedModel.callTool;
import static specloop.model.ScriptedModel.lastResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import specloop.change.Git;
import specloop.epic.Epic;
import specloop.epic.EpicPlan;
import specloop.epic.Splitter;
import specloop.harness.Agent;
import specloop.harness.AgentListener;
import specloop.harness.Limits;
import specloop.harness.Transcript;
import specloop.model.ScriptedModel;
import specloop.requirements.AnalystRun;
import specloop.requirements.Store;

/** An epic must never touch the repositories while it is planned, nor lose what a person wrote in the plan. */
class EpicTest {

    static final String API = """
            {"title":"Send the mail","repository":"api","fulfils":["REQ-001.1"],"details":"Use the mailer.",\
            "points":["POST /reset answers 202."]%s}""";
    static final String WEB = """
            {"title":"Add the form","repository":"web","fulfils":["REQ-001.1","REQ-001.2"],\
            "details":"# On the login page\\n\\n- small\\nRepository: none","points":["The form sends POST /reset."]%s}""";

    @TempDir Path home;
    Epic epic;

    @BeforeEach
    void setUp() throws IOException {
        repository("api");
        repository("web");
        epic = Epic.create(home.resolve("epic"), Epic.check(List.of(new Epic.Choice(home.resolve("api"), "true"),
                new Epic.Choice(home.resolve("web"), "true"))), "Reset passwords");
        identify(new Git(epic.root()));
        approve(epic.root(), "## Reset\n\n- A mail is sent\n- An unknown address shows an error\n");
    }

    void repository(String name) throws IOException {
        Path folder = Files.createDirectories(home.resolve(name));
        var git = new Git(folder);
        git.run("init", "--quiet", "--initial-branch=main");
        identify(git);
        Files.writeString(folder.resolve("Main.java"), "class Main {} // " + name);
        git.run("add", "--all");
        git.run("commit", "--quiet", "--message", "Start");
    }

    static void identify(Git git) {
        git.run("config", "user.name", "Ada");
        git.run("config", "user.email", "ada@example.com");
    }

    static void approve(Path folder, String draft) throws IOException {
        Files.writeString(folder.resolve(Store.DRAFT), draft);
        new Store(folder).approve();
    }

    static Function<List<Message>, ChatResponse> save(String... parts) {
        return c -> callTool("save_plan", "{\"parts\":[" + String.join(",", parts) + "]}");
    }

    static Agent agent(String instructions, List<?> tools, List<Function<List<Message>, ChatResponse>> script) {
        return new Agent(new ScriptedModel(script), instructions, tools, new Limits(20, 1), u -> 0,
                AgentListener.SILENT, new Transcript());
    }

    @SafeVarargs
    final void split(String comment, Function<List<Message>, ChatResponse>... steps) throws IOException {
        var script = new ArrayList<>(List.of(steps));
        script.add(c -> answer("Done"));
        epic.withCode(home.resolve("code"), code ->
                new Splitter(epic).run(code, comment, tools -> agent(Splitter.INSTRUCTIONS, tools, script)));
    }

    String plan() throws IOException {
        return Files.readString(epic.root().resolve(Epic.PLAN));
    }

    void edit(String from, String to) throws IOException {
        assertTrue(plan().contains(from), plan());
        Files.writeString(epic.root().resolve(Epic.PLAN), plan().replace(from, to));
    }

    @Test
    void readsAllRepositoriesAndLeavesThemAlone() throws IOException {
        Files.writeString(home.resolve("api/Main.java"), "not committed");
        split("", c -> callTool("list_files", "{}"), c -> {
            assertEquals("api/Main.java\nweb/Main.java", lastResult(c));
            return callTool("read_file", "{\"path\":\"api/Main.java\"}");
        }, c -> {
            assertTrue(lastResult(c).contains("class Main"));
            return save(API.formatted(""), WEB.formatted("")).apply(c);
        });
        assertEquals(List.of("api", "web"), epic.plan().parts().stream().map(p -> p.repository()).toList());
        assertEquals("On the login page\n\nsmall\nRepository - none", epic.plan().parts().getLast().details());
        assertEquals(List.of(), epic.plan().problems(epic));
        for (String name : List.of("api", "web")) {
            var git = new Git(home.resolve(name));
            assertEquals(1, git.run("worktree", "list").lines().count());
            assertEquals("main", git.run("branch", "--format=%(refname:short)"));
        }
        assertEquals("not committed", Files.readString(home.resolve("api/Main.java")));
    }

    @Test
    void theAnalystReadsTheRepositoriesButWritesInTheEpic() throws IOException {
        epic.withCode(home.resolve("code"), code -> new AnalystRun(new Store(epic.root()), code, epic.describe())
                .run("Also by phone", tools -> agent(AnalystRun.INSTRUCTIONS, tools, List.of(c -> {
                    assertTrue(c.get(1).getText().contains("- api\n- web"));
                    return callTool("list_files", "{}");
                }, c -> {
                    assertTrue(lastResult(c).contains("web/Main.java"));
                    return callTool("save_requirements", """
                            {"requirements":[{"title":"Phone","description":"","criteria":["A text is sent"]}],\
                            "assumptions":[],"questions":[]}""");
                }, c -> answer("Done")))));
        assertTrue(Files.readString(epic.root().resolve(Store.DRAFT)).contains("REQ-002.1: A text is sent"));
        assertFalse(Files.exists(home.resolve("api").resolve(Store.DRAFT)));
    }

    @Test
    void refusesPlansThatCannotWork() throws IOException {
        approve(home.resolve("api"), "## Mail\n\n- Sends nothing\n");
        split("", save(API.formatted("")), c -> {
            assertTrue(lastResult(c).contains("No part fulfils REQ-001.2"), lastResult(c));
            return save(API.formatted(""), WEB.formatted("").replace("\"web\"", "\"shop\"")).apply(c);
        }, c -> {
            assertTrue(lastResult(c).contains("must be one of: api, web"), lastResult(c));
            return save(API.formatted(",\"replaces\":[\"REQ-009.1\"]"), WEB.formatted("")).apply(c);
        }, c -> {
            assertTrue(lastResult(c).contains("REQ-009.1, which is not in the requirements of api"), lastResult(c));
            return save(API.formatted(",\"id\":\"PART-7\""), WEB.formatted("")).apply(c);
        }, c -> {
            assertTrue(lastResult(c).contains("There is no PART-7"), lastResult(c));
            assertFalse(epic.hasPlan());
            return save(API.formatted(",\"replaces\":[\"REQ-001.1\"]"), WEB.formatted("")).apply(c);
        });
        assertEquals(List.of("REQ-001.1"), epic.plan().parts().getFirst().replaces());
    }

    @Test
    void aPersonCanChangeThePlanByHand() throws IOException {
        split("", save(API.formatted(""), WEB.formatted("")));
        Files.writeString(epic.root().resolve(Epic.PLAN), plan().replace("# Plan\n", """
                # Plan

                ## Prepare the database

                Repository: api
                Fulfils: REQ-001.1

                Keep it small.
                Really.

                - A token can be
                  stored.
                """));
        var first = epic.plan().parts().getFirst();
        assertEquals("PART-3", first.id());
        assertEquals("Keep it small.\nReally.", first.details());
        assertEquals(List.of("A token can be stored."), first.points());
        assertEquals(List.of(), epic.plan().problems(epic));

        edit("\n## PART-1", "\nStray words\n\n## PART-1");
        var e = assertThrows(IllegalArgumentException.class, epic::plan);
        assertTrue(e.getMessage().contains("line 18: \"Stray words\""), e.getMessage());
    }

    @Test
    void theAgentSeesHandEditsAndTheyStayInTheHistory() throws IOException {
        split("", save(API.formatted(""), WEB.formatted("")));
        edit("Use the mailer.", "Use the new mailer.");
        split("Only one part", c -> {
            assertTrue(c.get(1).getText().contains("Use the new mailer."));
            assertTrue(c.get(1).getText().contains("The person says: Only one part"));
            return save(WEB.formatted(",\"id\":\"PART-2\"")).apply(c);
        });
        assertEquals(List.of("PART-2"), epic.plan().parts().stream().map(p -> p.id()).toList());
        var git = new Git(epic.root());
        assertTrue(git.run("show", "HEAD~1:plan.md").contains("Use the new mailer."));
        assertEquals("Change the plan\nEdit the plan by hand\nSplit the epic\nApprove requirements\nStart the epic",
                git.run("log", "--format=%s"));
    }

    @Test
    void noticesThatTheRequirementsChanged() throws IOException {
        split("", save(API.formatted(""), WEB.formatted("")));
        approve(epic.root(), Files.readString(epic.root().resolve(Store.APPROVED)).replace("A mail", "One mail"));
        var problems = epic.plan().problems(epic);
        assertTrue(problems.getFirst().contains("REQ-001.1, which is not an approved point"), problems.toString());
        assertEquals("No part fulfils REQ-001.3: One mail is sent", problems.getLast());
    }

    @Test
    void partsNameThoseTheyNeed() throws IOException {
        split("", save(WEB.formatted(",\"after\":[\"Send the mail\"]"), API.formatted("")), c -> {
            assertTrue(lastResult(c).contains("comes after PART-2, but there is no such part above it"), lastResult(c));
            return save(API.formatted(""), WEB.formatted(",\"after\":[\"send the mail\"]")).apply(c);
        });
        assertEquals(List.of(List.of(), List.of("PART-1")), epic.plan().parts().stream().map(p -> p.after()).toList());
        assertTrue(plan().contains("After: PART-1\n"));
    }

    @Test
    void aWrittenPlanIsReadBackTheSame() throws IOException {
        split("", save(API.formatted(""), WEB.formatted("")));
        EpicPlan plan = epic.plan();
        Files.writeString(epic.root().resolve(Epic.PLAN), plan.write());
        assertEquals(plan, epic.plan());
    }

    @Test
    void refusesWhatCannotTakePart() throws IOException {
        Files.createDirectories(home.resolve("new"));
        new Git(home.resolve("new")).run("init", "--quiet");
        var empty = assertThrows(IllegalArgumentException.class,
                () -> Epic.check(List.of(new Epic.Choice(home.resolve("new"), "true"))));
        assertTrue(empty.getMessage().contains("no commit yet"));
        var twice = new Epic.Choice(home.resolve("api"), "true");
        assertThrows(IllegalArgumentException.class, () -> Epic.check(List.of(twice, twice)));
        assertThrows(IllegalArgumentException.class, () -> Epic.checkNew(home.resolve("api"), List.of()));
        assertThrows(IllegalArgumentException.class, () -> Epic.checkNew(epic.root(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> Epic.checkNew(epic.repositories().getFirst().path().resolve("epic"), epic.repositories()));
    }
}
