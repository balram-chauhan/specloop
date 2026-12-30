# Stage 6: from requirements to reviewed code

Until now each command had one agent. `build` has up to six kinds, and they check each other. Allow about 45
minutes, in this order. Start with a free run, and keep its output open while you read:

```bash
git init /tmp/hello
java -jar target/specloop.jar requirements /tmp/hello "Anything" --demo
java -jar target/specloop.jar approve /tmp/hello --yes
java -jar target/specloop.jar build /tmp/hello --test "true" --demo --yes
```

## 1. Who decides: `delivery/Build.java`

Read the method `work`. It is an ordinary loop: check, review, fix, again. **The agents do the work, but plain
Java decides what comes next and when it is done.** We could have used an agent as the manager. Then it
could also skip the review on a bad day, or call unfinished work finished. A loop cannot.

There are three ways out: ready, problems left after three fixes, or tests not allowed. It also stops when
a fix changed nothing, because the next round would find the same again.

## 2. What a program can check: `delivery/Coverage.java`

The requirements have ids since stage 5. Here they pay off. Each test names the point it checks, so a few
lines of code can find points without a test, and tests for points that are gone.

This check runs before any reviewer. It costs nothing and is always right about what it checks. It cannot see
whether a test is any good: that is for a reviewer.

`build` also uses it to find out what to do. Points without a test are the open work, so you never have to
say what is new.

## 3. Four agents for the review: `review/Reviewer.java` and `review/Review.java`

| Agent | Its question |
| --- | --- |
| Requirements reviewer | Does the code do what each point says, and would the test notice if not? |
| Bug reviewer | Where does it break, and what else in the project does? |
| Security reviewer | Can it be misused, or give away a secret? |
| Verifier | Can I prove this finding wrong? |

- **Fresh conversations.** A reviewer never sees what the developer said. It gets the requirements, the
  change and the files.
- **Read-only tools.** No reviewer can "quickly fix" something. The verifier may write a test, but in a
  copy that is thrown away.
- **The verifier exists because reviewers are eager.** Ask a model for problems and it finds some. A
  developer agent that must fix false alarms makes good code worse.
- **Answers are checked.** A finding about a file that does not exist is refused, and so is a verdict that
  leaves out a finding. See `ReviewTools.java`.
- **Rules save money.** `needsSecurity` looks for words such as "password" or "path". When unsure, it says
  yes.

What the verifier cannot settle is shown to you at the end. It does not go to the developer.

## 4. Stopping in the middle: `runs/Steps.java`

A build can take an hour and hit a daily limit. How does it go on? Every step saves its result in a file. To
continue, **the program starts again from the top**, and finished steps give their saved result at once.
The interrupted one goes on from its own log, as in stage 3.

This has one condition: the program must take the same way again. So a decision may only depend on the results
of earlier steps, never on how the files look at the moment. Look for the step "compare" in `Build.java`. It
exists only for that reason.

`BuildTest.goesOnFromAnywhere` stops a build at each of its 17 model calls, once politely and once as if the
program was killed, and checks that the result is always the same.

## 5. Scoring: `evals/reviewers` and `evals/build`

- **Reviewers:** four changes with a planted bug and two clean ones. One clean change looks dangerous but is
  not. A missed bug and a false alarm both count as failures. If the verifier dropped a real bug, the
  output says so.
- **Build:** a new program, and a project whose requirements changed. Hidden tests decide. "Called ready, but
  the hidden tests fail" is the worst result, because then all our checks missed something.

Are four agents better than one? We do not know yet, so do not take it from us:

```bash
java -jar target/specloop.jar eval --agent reviewers --provider gemini --yes
java -jar target/specloop.jar eval --agent reviewers --provider gemini --yes --single
```

If one does as well, we should keep the simpler version.

## What is missing

- The design also names scans for known bugs and unsafe libraries. There is no such step. If your project has
  such tools, put them in the `--test` command.
- The reviewers run one after the other. At the same time would be faster, but free plans allow only a few calls
  a minute.

## Try it yourself

1. Look at the run you made: `runs`, then `runs` with its id. Find the finding and its fix.
2. Build something small with Gemini, starting from `requirements`. Then use `--from` to change it.
3. Run `review . --since HEAD~1` on this project. Do you agree with the findings?
