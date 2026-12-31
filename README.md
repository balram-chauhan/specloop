# specloop

An open source tool that takes requirements, delivers tested code, and keeps the two in step.
It was built in stages on Spring Boot and Spring AI, so that every part can be understood. These are the
commands:

| Command | What it does |
| --- | --- |
| `requirements` | Turns what you want into requirements, and corrects them as often as you like |
| `approve` | Accepts the requirements and commits them to your project |
| `build` | Turns the approved requirements into reviewed code, on a branch of its own |
| `epic` | Delivers work that is too large for one pull request, also across several repositories |
| `maintain` | Checks that requirements, code and tests still fit together, and proposes what to do if not |
| `review` | Lets the reviewers look at any change |
| `ask` | Answers a question about a code folder. It can only read |
| `change` | Makes a small change to a project, on a branch of its own, and runs the tests |
| `eval` | Scores an agent on sample tasks with known outcomes |
| `runs` | Lists earlier runs, or shows everything that happened in one |
| `resume` | Goes on with a run that stopped early |

## Install

On a Mac, or on Linux with [Homebrew](https://brew.sh). This also installs the Java it needs:

```bash
brew install balram-chauhan/tap/specloop
```

Anywhere else, install Java 25, download `specloop.jar` from the
[latest release](https://github.com/balram-chauhan/specloop/releases/latest), and use
`java -jar specloop.jar` wherever this page says `specloop`. It also needs git.

To build it from the source code, you need Java 25. Maven comes with the project:

```bash
git clone https://github.com/balram-chauhan/specloop.git && cd specloop
./mvnw package                                        # build and run the tests
alias specloop="java -jar $PWD/target/specloop.jar"   # until you close the terminal
```

## Try it

In a folder with code:

```bash
specloop ask . "How does the loop end?" --demo   # free stand-in, no account
```

The stand-in shows the steps but cannot really answer. For real answers, sign in to the Claude
API. It is billed by use, separately from a Claude subscription.

```bash
ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart

specloop ask . "How does the loop end?"
specloop ask . "How does the loop end?" --model claude-haiku-5-5   # much cheaper
```

### Free models

Free models vary in quality, and one may choose tools badly or stop early where a stronger one
would not.

**Google Gemini** has a free plan. Create a key at
[aistudio.google.com/apikey](https://aistudio.google.com/apikey).

```bash
export GEMINI_API_KEY=your-key
specloop ask . "How does the loop end?" --provider gemini
```

On the free plan, Google uses what you send to improve its products, so do not use it with private
code. The default is `gemini-3.5-flash-lite`. `gemini-3.6-flash` and `gemini-3.8-flash` are
stronger but may allow far fewer calls a day. [Your limits](https://aistudio.google.com/rate-limit)
are shown in AI Studio. The program cannot tell which plan a key is on, so the cost it prints is
what a paid key would be charged. On the free plan you pay nothing.

**OpenRouter** runs free models on the internet. Create a key at
[openrouter.ai/keys](https://openrouter.ai/keys); no payment is needed. Without buying credits you
get 50 model calls a day, and one question often takes 3 to 10.

```bash
export OPENROUTER_API_KEY=your-key
specloop ask . "How does the loop end?" --provider openrouter
```

The free list changes often. If the default is gone, choose another model whose name ends in
`:free` from [the current list](https://openrouter.ai/models?max_price=0&supported_parameters=tools)
and pass it with `--model`. Some free models only run if you allow training on your prompts in
OpenRouter's privacy settings. Do not use those with private code.

**Ollama** runs a model on your own computer, so your files stay there. The default model needs a
download of about 14 GB and enough memory to hold it. Set the context length in Ollama's settings
to 64K if your memory allows it, and at least 32K. With less, the model can lose the start of the
conversation.

```bash
ollama pull gpt-oss:20b
specloop ask . "How does the loop end?" --provider ollama
```

### Limits

An agent stops after 40 model calls or about $0.50, whichever comes first. For `build` and `review`, the
limit is $2.00 for all agents together. Change that with
`--max-calls` and `--max-cost`. Add `--trace` to see everything the tools return to the model.

When a conversation passes 100,000 tokens (24,000 with Ollama), the agent writes notes for itself and
goes on from those. `--max-context` changes that.

> The files the agent reads are sent to the model's provider. `.env` files, private keys and
> `.git` are never read, but check that you are happy to share the rest.

## Write the requirements

Work in a git repository. For a new product, an empty one will do:

```bash
git init ../convert
specloop requirements ../convert "A command line program that converts temperatures"
```

An agent, the analyst, writes `requirements-draft.md` there. The program shows what changed, what the
analyst assumed and what it wants to ask you. Then correct it as often as you like:

```bash
specloop requirements ../convert "Only Celsius and Fahrenheit. One decimal."
specloop requirements ../convert          # after you edited the draft: check it
specloop requirements ../convert --show   # what is different from the approved version
specloop requirements ../convert --undo   # back to the version before
```

In a new project, the analyst asks which language and framework you want. Your answer, such as
`requirements ../convert "Python, no framework"`, goes under "Technology" in the draft, and you approve it with
the rest. Choose the `--test` command of `build` to match.

When it checks your own edits, the analyst can only ask questions. It cannot change your words.

```bash
specloop approve ../convert
```

This saves the draft as `requirements.md` and commits that file in your name. Only you can approve. Later
changes go the same way, starting from the approved version.

Every point has a permanent id, such as `REQ-001.2`. If you reword a point, it gets a new id, because
tests for the old words prove nothing about the new.

## Build what you approved

```bash
specloop build ../convert --test "java Tests.java" --provider gemini
```

`--test` is the command that runs the project's tests. In a new project, the developer agent creates what
the command needs. Then this happens:

1. An **architect** splits the work into tasks. It covers every point that has no test yet.
2. A **developer** does each task and writes the tests, which name the ids of the points they check.
3. A plain program runs the tests and checks that every point has one.
4. **Reviewers** look at the change, each with one question: does it do what the requirements say, where
   does it break, and can it be misused? The last one is left out for small changes that touch nothing
   sensitive.
5. A **verifier** tries to prove each finding wrong, and drops the false alarms.
6. Confirmed problems go back to the developer, up to three times. Then steps 3 to 5 are done again.

The result is on a branch. You decide:

```bash
git merge specloop/20261230-091502-123                       # take it
specloop build ../convert --test "java Tests.java" \
    --from specloop/20261230-091502-123 "Shorter messages"   # change it
```

`--from` also works after you corrected and approved the requirements. The earlier work is kept, and
brought in line with them.

A build takes many model calls, easily 30 to 100, so mind your daily limit. If it runs out, use `resume`
the next day. All agents together stop at $2.00 unless you set `--max-cost`. Add `--demo` to see the steps
free of charge. The warning about running tests [below](#change-a-project) applies here too.

To have only the reviewers look at something, commit it and name where it started:

```bash
specloop review . --since main --test "./mvnw test"
```

## Deliver an epic

An epic is too large for one pull request, and may need several repositories. It gets a folder of its own, next
to them. Give each repository together with the command that runs its tests:

```bash
specloop epic new ../reset-password "Users can reset a forgotten password by mail" \
    --repo ../api --test "./mvnw test" \
    --repo ../web --test "npm test"
```

The analyst reads all of them and writes one set of requirements. Correct and approve it as for a single
project, with the epic's folder: `requirements ../reset-password "..."`, then `approve ../reset-password`. Then:

```bash
specloop epic plan ../reset-password
```

An agent splits the epic into parts. Each part becomes one pull request: it changes one repository, can be
tested by itself, and leaves everything working once it is merged. The plan also says which parts need others, under "After". You can take the plan as it is. If you want
the work to be split in another way, there are two ways to change it:

```bash
specloop epic plan ../reset-password "Put the database change into its own pull request"
specloop epic show ../reset-password   # after you edited plan.md there: check it, free
```

`epic show` tells you if a part names an unknown repository, or if a point of the epic is in no part. If you
approve other requirements later, `epic plan` without a comment brings the plan in line with them.

Then let it work. This needs GitHub's command line tool, [gh](https://cli.github.com), signed in with `gh auth
login`:

```bash
specloop epic run ../reset-password
```

It asks once before it starts. From then on, you only decide on pull requests:

1. It builds all parts that do not need others, at the same time, with the same tests and reviewers as `build`. Each
   gets a pull request as soon as it is ready.
2. **Merge one**, and the parts that were only waiting for it begin. **Or comment** on it or on a line, and it changes
   the pull request and answers. Start a comment with `note:` if it is not for the agent.
3. If a merge puts another open pull request in conflict, it brings that one up to date by itself.
4. When the last part is merged, the epic is done.

Three parts are built at the same time. `--parallel 5` changes that. On a free plan with few calls a minute, use
`--parallel 1`: the pull requests still do not wait for each other. Tests always run one at a time, because two
runs could want the same port or database.

If you skip `epic plan`, `epic run` makes the plan itself. You can push commits to the branch of a pull request.
They are kept, and the next change builds on them. You can also change the parts in `plan.md` that were not started.
If the agents cannot finish a part, you get a draft pull request that says what is wrong.

You can stop with Ctrl+C at any time and use `epic run` again later. `--no-wait` does what can be done now and ends.
`epic show` tells you where everything is.

> `epic run` runs code that agents wrote, without asking each time, and pushes and comments with your GitHub
> account. Each build stops at $2.00 unless you set `--max-cost`, and there is no limit for the whole epic. In a public repository, it only listens to the
> owner, members of the organization and invited people. It has no way to merge.

Everything starts from the main branch on GitHub. The files and branches you are working on are not touched.

## Keep it in step

Later, people change the code by hand, and tests break. From time to time, or after a pull, run:

```bash
specloop maintain ../convert --test "java Tests.java" --provider gemini
```

1. The analyst looks at every commit that was made by hand since the last time. If the product does something
   new, it proposes requirements. If a change breaks an approved point, it asks you which one is right. You
   decide on the draft as always, and run `maintain` again.
2. If tests fail, or a point has no test, the developer repairs that on a branch, and the reviewers look at it.

If nothing changed and nothing is broken, no agent is called and it costs nothing. `maintain` changes neither
your code nor what you approved.

With `--check`, it only looks, without any agent or key. The exit code is 1 if something is broken, so you can
use it on a build server:

```bash
specloop maintain . --test "./mvnw test" --check
```

`requirements <folder> --discard` puts a draft aside if you do not want it.

## Change a project

The project must be a git repository with everything committed. Tell the program how to run its
tests:

```bash
specloop change ../my-project "Add a --version option" --test "./mvnw test"
```

The agent works in a separate copy of the project. When it is done, the program runs the tests
itself and leaves the result on a new branch. Your own files do not change until you merge it. Add
`--demo` to see the steps with the free stand-in.

> **Tests run code that the agent wrote, with the same access to your computer as you have.** The
> program asks before each run, and hides environment variables that look like keys, but this is not
> a sandbox. Use `--yes`, which skips the question, only in a container or a virtual machine.

### See what the model is sent

Add `--show-calls` to print the full request and response of every model call: the instructions, the
conversation so far, the description of every tool, and the reply. It works with `ask`, `change`,
`requirements`, `eval` and `resume`.

```bash
specloop ask . "How does the loop end?" --provider gemini --show-calls
```

They are also saved as one file each, in the folder `calls` of the run. `runs` with the run's id shows
where that is. Your key is not in them.

## Go on after a stop

A run can stop because it reached a limit, the daily quota ran out, the connection failed, or you
pressed Ctrl+C. Every run is saved as it happens, so it can go on from there:

```bash
specloop runs                         # list them, newest first
specloop runs 20261230-091502-123     # show everything that happened in one
specloop resume                       # go on with the newest that stopped
specloop resume 20261230-091502-123   # or with a certain one
```

The model stays the same, and the limits start again from zero.

> Runs are saved in `.specloop/runs` in your home folder. They hold everything the agent read, so
> treat them like the code itself. Delete a run's folder when you no longer need it.

## Score the agents

The sample tasks come with the source code, so run this in a copy of it.

```bash
specloop eval --provider gemini
```

This runs the tasks in [`evals`](evals) and prints how many were solved. It makes real model calls,
perhaps 5 to 15 for each task, so mind your daily limit. `--only 01` runs one task, and `--repeat 3`
runs each three times, because an agent's results vary. To see why a task failed, pass the id at the
end of its line to `runs`.

```bash
specloop eval --agent analyst --provider gemini
```

This scores the analyst on the sample requests in [`evals/analyst`](evals/analyst): clear, vague and
contradictory ones, and changes made by hand, among others. Two more need `--yes` or your answers, because they run tests:

| `--agent` | What is scored |
| --- | --- |
| `reviewers` | Changes with planted bugs, and clean ones. A missed bug or a false alarm is a failure |
| `build` | The whole flow, from approved requirements to a branch, and a repair. Hidden tests decide |

`--agent reviewers --single` uses one reviewer for everything, so that you can compare.

## Where things are

| Package | Responsibility |
| --- | --- |
| `harness` | One agent with its limits, around Spring AI's loop. Start with `Agent.java` |
| `model` | Connecting to a model, prices, and the scripted stand-in |
| `tools` | What the agent can do, and the rules about which files it may touch |
| `change` | Making a change in a separate copy, and checking it |
| `requirements` | The requirements file, its ids, and the analyst |
| `epic` | Work across several repositories, and how it is split into pull requests |
| `delivery` | The build: what comes next, and when the work is done. Start with `Build.java` |
| `review` | The reviewers and the verifier |
| `maintenance` | Finding out what no longer fits together |
| `runs` | Saving each run, and reading it back |
| `evals` | Scoring the agents |
| `cli` | The commands |

Walkthroughs: [stage 9](docs/stage-9.md), [stage 8](docs/stage-8.md), [stage 7](docs/stage-7.md), [stage 6](docs/stage-6.md), [stage 5](docs/stage-5.md), [stage 3](docs/stage-3.md), [stage 2](docs/stage-2.md), [stage 1](docs/stage-1.md)

## Publish a release

Set the version in `pom.xml` and `RootCommand.java` and merge that. Then open "Release" under Actions and press
"Run workflow". It runs all tests, tags the version and publishes `specloop.jar`. After that, run "Update" in
[homebrew-tap](https://github.com/balram-chauhan/homebrew-tap/actions).

## License

[MIT](LICENSE)
