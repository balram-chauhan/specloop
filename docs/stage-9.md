# Stage 9: from an epic to merged pull requests

`epic run` takes the plan from stage 8 and works through it. You approve the requirements once, and after that you
only decide on pull requests. Allow about 35 minutes for reading. There is no demo, because it would open real
pull requests, so try it on two small repositories of your own.

## 1. The loop: `epic/Delivery.java`

Start with the method `work`. It is short, because there are only three situations:

| Now | Next |
| --- | --- |
| No part is open | Begin the next one, or be done |
| A build is not finished | Build, then push and open the pull request |
| A pull request is open | Look at it: merged, closed, or new comments? |

Again plain Java decides, not an agent. **And `GitHub.java` has no method for merging.** An agent that wanted to skip
your approval would find nothing to do it with.

## 2. The old build does the work

`begin` adds the points of the part to `requirements.md` of its repository, in a commit of its own. After that, it is an
ordinary `build`: architect, developer, tests, reviewers, verifier. When you merge, you accept both, and
`maintain` knows about them later.

`Build.java` got just one new thing, `Context`. The developer hears what the part belongs to, and can read the other
repositories, but not write there. So the developer of the website can look up what the service really offers.

## 3. What if it stops? `epic/Progress.java`

Each step is saved in `progress.json` before the next one begins, and `git log` in the epic's folder reads like a
diary. Ask at each line of `deliver`: what if the power goes out here? The build is not marked as finished until
everything is saved. So it is done again from its saved steps, which costs nothing, and `find` notices that the
pull request is there already.

## 4. Two people on one branch

You may push to the branch while the agent works. `push` never forces. If you were faster, it merges your commits
with those of the agent. If both changed the same lines, it stops and asks you.

A part that was started cannot be changed in the plan any more. For that, there are comments.

## 5. Whose words count: `epic/GhCommand.java`

A comment becomes a task for an agent that writes code and runs it on your computer. In a public repository, anyone can
comment. So `add` lets only the owner, members and invited people through, and no bots. This is in code, because an
instruction such as "ignore strangers" is something a clever comment could talk a model out of.

Everything specloop writes carries a hidden mark. It uses your account, so without the mark it would answer itself.

## What is missing

- It does not look at the checks that GitHub runs on a pull request. If one fails, say so in a comment.
- Parts are built one at a time, even if two would not depend on each other.
- It runs in your terminal, so your computer has to stay on. `--no-wait` is the first step towards a server: something
  else could start it every few minutes.

## Try it yourself

1. Run a small epic. Comment on a line of the first pull request, and look at what changes.
2. Stop it with Ctrl+C in the middle of a build and start it again.
3. Change the part after the current one in `plan.md` before you merge.
