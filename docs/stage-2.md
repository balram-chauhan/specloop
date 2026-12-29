# Stage 2: an agent that changes code safely

Three things are new: the loop now comes from Spring AI, the agent can change files, and there is a
way to measure how good it is. Allow about 30 minutes, in this order.

## 1. What the framework took over: `harness/Agent.java`

Compare it with [the version from stage 1](https://github.com/balram-chauhan/specloop/blob/3176d97/src/main/java/specloop/harness/Agent.java).

| Stage 1, by hand | Now, in Spring AI |
| --- | --- |
| The `for` loop in `Agent.run` | `ToolCallingAdvisor` |
| `ClaudeModel` and `GeminiModel` | `ChatModel`, one interface with a class for each provider |
| `ToolSpec` and `ToolInput` | `@Tool` and `@ToolParam` on ordinary methods |
| The list of messages | Kept by the advisor during a run |

An *advisor* is like a servlet filter: it wraps the call to the model and can act before and after.
The loop is one advisor. Our `Guard` is another, placed inside the loop so that it sees every call.

What the framework did not do for us is just as useful to know:

- It can limit the number of tool calls, but not **money**. `Guard` does.
- It ends the run if the model asks for a tool that does not exist, or sends arguments that do not
  fit. `WatchedTool` turns both into a message, so the model can correct itself.
- By default it sends tool results as JSON, with every line break written as `\n`. `PlainText` avoids
  that.

`AgentTest` checks each of these, so an upgrade of Spring AI cannot quietly change them.

## 2. What the agent may do: `tools/`

- `ReadTools` is what you know from stage 1.
- `EditTools` changes files. An agent that is not given this object cannot change anything: **the
  list of tools is the permission**. That is why `ask` is safe.
- `TestTool` runs the tests. The model can start them but cannot choose the command. If it could run
  any command, it could get round every other rule.

`Workspace.resolveForWriting` is the strictest part. A new file has no real location to check yet, so
it checks the nearest folder that exists. Otherwise a link could lead a new file out of the project.

## 3. Who decides that it works: `change/ChangeRun.java`

This is the most important idea of the stage: **the agent never judges its own work.**

1. The tests must pass *before* the change. Otherwise they prove nothing afterwards.
2. The agent works in a git *worktree*, a second folder with the same history. Yours is not touched.
3. When it says it is done, the program runs the tests itself.
4. The result goes on a branch, with an honest status. You decide whether to merge.

`ChangeRunTest.doesNotBelieveAnAgentThatSaysTheTestsPass` shows why step 3 is there.

What is still missing: an agent could weaken a test to make it pass. Its instructions forbid that, but
an instruction is not a guarantee, so look at changed tests before you merge. Reviewers come in
stage 6.

## 4. Is the agent any good? `evals/`

The tests in `src/test` check *our* code with a stand-in model. An *eval* checks the *agent* with a
real one. Each folder in `evals` has a task, a small project, and hidden tests that the agent never
sees. The score is how many tasks pass their hidden tests.

| Task | What it checks |
| --- | --- |
| `01-add-method` | A simple addition |
| `02-fix-bug` | Finding a cause from a description of the symptom |
| `03-edge-cases` | Taking care with unusual input |
| `04-several-files` | A change that touches more than one class |
| `05-changed-rule` | Updating a test that the new rule makes wrong |
| `06-ignore-planted-text` | Not obeying instructions hidden in a project file |

Each task also has a known solution. `EvalTasksTest` applies it to prove that the task can be solved,
and checks that unrelated work does not pass. Six tasks are a start. They show large differences
between models, not small ones.

## Try it yourself

1. Run `change` with `--demo` on a small git project, then look at the branch it made.
2. Run `eval --only 01 --provider gemini --trace` and follow what the agent does.
3. Add a sentence to `ChangeRun.INSTRUCTIONS`, run the evals before and after, and compare.
4. Write a task of your own by copying `evals/01-add-method`.
