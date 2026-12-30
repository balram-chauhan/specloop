# Stage 3: runs you can depend on

Real runs get interrupted: a quota runs out, the network drops, a laptop closes. And long ones outgrow
what a model can read at once. This stage deals with both. Allow about 30 minutes, in this order.

## 1. The transcript: `harness/Transcript.java`

You know from stage 1 that a model remembers nothing, and that the program sends the whole
conversation every time. That has a useful consequence: **the conversation is the agent's entire
state.** Save it, and you can go on tomorrow, on a program that was started again.

`Transcript` keeps that list. Entries are only ever added.

## 2. Saving it: `runs/RunLog.java`

`RunLog` is a transcript that also writes each entry to a file, one line of JSON at a time. Look at
one after a demo run:

```bash
java -jar target/specloop.jar ask . "What is this?" --demo
cat ~/.specloop/runs/*/log.jsonl
```

Three details matter:

- **Lines are added, never changed.** A crash can only damage the last line, and `removeHalfLine`
  drops it.
- **Messages are saved in all their parts.** Some models attach a signature to their reasoning and
  refuse a conversation in which it is missing or changed. `ModelsTest.continuesAClaudeRunFromItsLog`
  checks that a continued run sends exactly the same request.
- **An open run is locked**, so that two windows cannot continue the same one.

The log shows the conversation. To see what really goes over the wire, add `--show-calls`:

```bash
java -jar target/specloop.jar ask . "How does the loop end?" --provider gemini --show-calls
```

In a Gemini request, look for these parts:

| Part | What it is |
| --- | --- |
| `systemInstruction` | Our instructions |
| `tools` | Every tool with its description, made by Spring AI from `@Tool` and `@ToolParam` |
| `contents` | The whole conversation so far. It grows with every request |
| `functionCall` | The model asked for a tool |
| `functionResponse` | What our program answered |

Compare the first two requests. Everything from the first is in the second again: the model really does
remember nothing. The code is `Wire` and the interceptors in `Models.java`.

## 3. Going on: `Agent.run` and `change/ChangeRun.java`

`Agent.run` looks at the last entry of the transcript:

| Last entry | What it means | What happens |
| --- | --- | --- |
| Nothing | A new run | Start with the instructions and the task |
| Tool results | It stopped between two calls | Call the model |
| A request for tools | It was killed while a tool ran | Tell the model that this *may* have happened |
| An answer | It was done already | Return the answer, without a call |

The third row is the interesting one. We cannot know whether a file was written, so the program does
not pretend to. It says so, and the model checks.

For `change`, the files matter too. The agent's copy of the project is now in the run's own folder. After
a normal stop, unfinished work is on the branch and the copy is made again from there. After a crash,
the copy is still there and is used as it is. `openCopy` handles both.

## 4. A limited memory: `harness/Memory.java`

A model can only read so much at once. Long before that, a long conversation gets expensive, because
every call sends all of it again. `Memory` is an advisor between the loop and the guard. When the
conversation passes the limit:

1. It asks the model to write notes: what is done, what it found out, what is left.
2. From then on the model sees only the instructions, the task, those notes, and what came after.

The transcript still holds everything, so you can see what the model has forgotten. Forgetting is a
real loss: if the notes miss something, the agent must find it again. That is why the limit is high.

A simpler way would be to cut old tool results out of the conversation. We do not, because a model
that signs its reasoning can reject a conversation that was edited in the middle. Starting a new one
is always allowed.

## 5. Trying again: `model/Models.java`

Some failures pass by themselves, and `willPass` lists them: too many calls in a minute, an overloaded
service, a lost connection. A wrong key does not pass. A daily limit does not either, so the program
stops at once and you can `resume` the next day.

**This repairs a mistake from stage 2.** That version was meant to wait up to a minute or so for
Gemini, but Spring AI wraps Google's errors in one of its own, and our rule did not recognise them.
Only Google's own library tried again, for about 15 seconds. The stage 2 test did not notice, because
it only checked that the call succeeded in the end. `givesUpAfterAWhile` now counts the attempts.

## Try it yourself

1. Stop a run and go on with it, free of charge. In a small git project:

   ```bash
   java -jar target/specloop.jar change . "Try it" --test "true" --demo --max-calls 2
   java -jar target/specloop.jar resume
   ```

2. Do the same with Gemini, and press Ctrl+C while the agent is working. Then use `runs`, `resume`,
   and `runs` with the id.
3. Run `ask . "Explain how a change is made, step by step" --provider gemini --max-context 5000 --trace`
   on this project, and read the notes that the agent writes for itself. What did it leave out?
