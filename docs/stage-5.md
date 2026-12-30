# Stage 5: requirements you can correct

Until now you told the agent what to do in one sentence. From here on, the wishes for a product are
written down, corrected until they are right, and approved by you. Stage 4 became part of stage 2, so this
one follows stage 3. Allow about 30 minutes, in this order.

## 1. A second agent: `requirements/AnalystRun.java`

The analyst uses the same `Agent` class as before: the same loop, limits, log and `resume`. **An agent's
role is only its instructions and its tools.** Read `INSTRUCTIONS`, then see which tools it gets:

| You run | Tools | So it can |
| --- | --- | --- |
| `requirements <folder> "..."` | read files, `save_requirements` | change the draft |
| `requirements <folder>` | read files, `save_questions` | only ask, because the draft holds your own words |

The second row could have been a sentence in the instructions: "do not change anything". A model can
ignore a sentence. It cannot use a tool that it does not have.

## 2. An answer that is data: `requirements/AnalystTools.java`

Earlier agents ended with text for you to read. Here the program must go on working with the answer, so
it has to have a fixed form. There are two usual ways to get that:

- Ask for JSON as the final answer. Spring AI has `BeanOutputConverter` for this.
- Give the model a tool, and take the answer from its arguments.

We use a tool. Each argument has a type and a description, made from the `Proposed` record. More
important, a tool can answer. If the analyst names a requirement that does not exist, it gets an error at
once and corrects itself, in the loop you already know.

The model only passes what it adds or changes. If it had to repeat everything, it could lose a
requirement without anyone noticing.

Some models describe their result and forget to save it. `AnalystRun.run` reminds them once.

## 3. Work for plain code: `requirements/Ids.java`

Every point gets a permanent id. From the next stage on, tests will name the id they prove. The rules:

- The same words keep their id.
- New words get a new id, even if the change is small. "8 characters" and "12 characters" need
  different tests.
- An id is never used again. That is why the approved file has a list named "Removed".

The agent has no part in this. **What a few lines of code can decide for certain is not a job for a
model.**

## 4. Draft and approval: `requirements/Store.java` and `cli/ApproveCommand.java`

- `requirements-draft.md` is the version you work on, with the agent or by hand.
- `requirements.md`, *as committed in git*, is what you approved.

Nothing else decides what is approved. No agent has a tool for it. If questions are still open,
`approve` shows them and leaves the choice to you. The assumptions you accepted go into the commit message.

`Markdown.java` reads the file back after you edited it. If it cannot place a line, it stops and names
the line. Skipping it would quietly lose something you wrote.

## 5. Scoring the analyst: `evals/analyst` and `evals/AnalystTask.java`

There are no tests to run on a requirement, so how do you score it? Look at `04-small-change`:

- `expect.txt` has rules such as `keeps: REQ-001.1` and `a point says: \b12\b`. They look for ids and
  exact values, which a good result must contain however it is worded.
- `good.json` and `bad.json` are two prepared results. `AnalystTasksTest` checks that the rules accept
  the first and reject the second.

These rules have a limit. They notice a missing value or an invented feature that we thought of, but not
whether a requirement is well written. That needs a person, or a second model with a checklist. We can
add one when we have seen where the simple rules fall short.

## Try it yourself

1. Go through all the steps free of charge:

   ```bash
   git init /tmp/hello
   java -jar target/specloop.jar requirements /tmp/hello "Anything" --demo
   # now edit /tmp/hello/requirements-draft.md
   java -jar target/specloop.jar requirements /tmp/hello --show
   java -jar target/specloop.jar approve /tmp/hello
   ```

2. Do it with Gemini and a product of your own. Give it two wishes that contradict each other. Does it ask?
3. Run `eval --agent analyst --provider gemini`. For a task that fails, use `runs` with its id to read the
   draft. Was the analyst wrong, or the rule?
