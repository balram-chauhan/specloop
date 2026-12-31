# Stage 8: an epic across several repositories

`build` puts everything on one branch of one repository. That is too much to review for an epic, and an epic
often needs a service and a website at the same time. This stage splits an epic into pull requests. The next one
will build them one after the other. Allow about 25 minutes. Start with a free run:

```bash
for name in api web; do
    git init /tmp/$name && git -C /tmp/$name commit --allow-empty -m "Start"
done
java -jar target/specloop.jar epic new /tmp/epic "Anything" --demo \
    --repo /tmp/api --test true --repo /tmp/web --test true
java -jar target/specloop.jar approve /tmp/epic --yes
java -jar target/specloop.jar epic plan /tmp/epic --demo
```

## 1. Where an epic lives: `epic/Epic.java`

It belongs to none of its repositories, so it has a folder of its own, which is a git repository too. That has a
nice effect: `requirements`, `approve`, `--undo` and the ids work there without any change. And every version
of the plan is a commit, so nothing you wrote can be lost.

Look at `withCode`. An agent may only read inside one folder, and that rule stays. So we put a copy of every
repository next to each other in one folder. The agent sees `api/...` and `web/...`, and the rules in
`Workspace` did not have to change.

## 2. What makes a good part: `epic/Splitter.java`

Read `INSTRUCTIONS`. Three of its rules carry the most weight:

- **One repository for each part**, because a pull request cannot span two.
- **Everything works after every merge.** So the service offers something new before the website uses it.
- **Agreements are written down exactly, in both parts.** The developer of the website never sees the
  conversation of the developer of the service. If the plan only says "calls the reset service", the two will
  guess differently, and the tests on both sides will still pass.

## 3. Two levels of points

| | Example | Who decides |
| --- | --- | --- |
| Epic, `requirements.md` | A user who forgot the password gets a mail | You approve it |
| Part, `plan.md` | `POST /reset` answers 202, also for an unknown address | The agent writes it, you can change it |

No test in one repository can check the first kind, if it needs both. The second kind can be checked in one
repository alone. `Fulfils:` connects the two, so a program can see whether something was forgotten.

## 4. The same checks for everyone: `epic/EpicPlan.java`

You can edit `plan.md`: words, order, whole parts. The method `problems` checks it, whether you or the agent
wrote it. If the agent gets something wrong, it hears so at once and corrects itself. If you do, `epic show` tells
you. The file also refuses text it cannot place, because dropping that would quietly lose your words.

You do not have to approve the plan. You approved what the epic does, and you will decide on every merge. The
steps in between are only yours if you want them to be.

## What is missing

- **Building the parts.** Next: build one, open its pull request, wait for your merge, go on with the next.
  Comments on the pull request and commits you add yourself will be taken into account.
- No eval yet for how well an epic is split. A real one will show what to measure.

## Try it yourself

1. Move `PART-2` above `PART-1` in `plan.md` and run `epic show`. Then delete one of them. What does it say?
2. Plan something real for two of your own repositories. Would you have split it the same way? If not, say so with
   `epic plan <folder> "..."`.
