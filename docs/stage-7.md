# Stage 7: keeping requirements and code in step

A product is not finished when it is merged. Someone fixes something by hand, a library changes, a test
breaks. After a year, the requirements describe a product that no longer exists. `maintain` works against
that. This is the smallest stage, because it mostly puts earlier parts together. Allow about 20 minutes.

## 1. Changes made by hand: `maintenance/HandMade.java`

How do you find out that requirements are out of date? You could give an agent the whole project and ask. That
is expensive, and it would find something every time. Git already knows better: it can list the commits
since the last look. We leave out what our own agents wrote, because that was made for a request.

What is left goes to the analyst, together with the requirements. Where the last look ended is kept in git
under `refs/specloop/compared`, so each commit is looked at once.

That mark stays in your copy of the project and is not pushed. In a new clone, it starts at the last approval.

## 2. Who is right, the code or the requirement?

If the code accepts 8 characters and the requirement says 12, a program can see the difference. Nobody but
you can know which one was meant. Look at `compare` in `AnalystRun.java`: the analyst may describe something
new, but **when a change breaks an approved point, it has to ask.** An agent that always follows the code
would turn every bug into a requirement.

Its answer is an ordinary draft. You correct it, approve it or `--discard` it, as in stage 5.

## 3. Failing checks: `maintenance/Maintenance.java`

If there is a draft, `maintain` stops there. A failing test may be right or out of date, and that depends on
what you decide. Only when the requirements are settled does it look at the tests.

A repair is a `build` that starts from your current version. Look for `NOTHING_TO_DO` in `Build.java`: that
one check was almost all that had to be added. The developer gets the output of the tests, and the
reviewers and the verifier look at the result as always.

## 4. The free check

`--check` uses no agent. It names the changes that were not compared yet, runs the tests, and matches them with
the requirements. This is the part to run on every push. Agents cost money and vary, so call them when
something needs a proposal, not to find out whether something is wrong.

## 5. Scoring

Three new analyst tasks: a new feature by hand, code that was only tidied up, and an approved point that was
broken under the title "Sort the checks". In the second one the right answer is to do nothing, which is
hard for an agent that was asked for something. `evals/build/03-repair` has a failing test to repair.

## Try it yourself

1. Take a project you built in stage 6. Change what it prints, commit, and run `maintain`.
2. Then only rename a variable, commit, and run it again. Does the analyst leave the requirements alone?
3. Put `maintain --check` into a GitHub workflow of one of your projects.

## The whole picture

| You | Agents | Plain Java |
| --- | --- | --- |
| Say what you want | Analyst writes requirements | Gives ids, keeps versions |
| Approve | Architect, developer | Runs tests, matches them with the ids |
| Decide on the merge | Reviewers, verifier | Decides when the work is done |
| Decide what was meant | Analyst, developer | Notices what no longer fits |
