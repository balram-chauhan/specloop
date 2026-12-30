# Stage 1: the agent loop

> This describes the code as it was at the end of stage 1, with a loop written by hand. You can still
> [read it on GitHub](https://github.com/balram-chauhan/specloop/tree/3176d97), or run
> `git checkout 3176d97`. Stage 2 moved the loop into Spring AI.

Read the code in this order. It takes about 20 minutes, and `Agent.java` is the part that matters
most.

## 1. The conversation: `model/Message.java`

A model remembers nothing between calls. The program keeps the conversation as a list and sends
all of it, every time. There are three kinds of entry:

| Entry | Who wrote it |
| --- | --- |
| `Message.User` | You |
| `Reply` | The model: some text, and perhaps requests to run tools |
| `Message.ToolResults` | Our program: what those tools returned |

`Message` is a *sealed* interface, so the compiler knows there are only these three. The `switch`
in `ClaudeModel` will not compile if somebody adds a fourth and forgets to handle it.

## 2. The loop: `harness/Agent.java`

Look at `run`. This is a run with one tool:

```
you      "What does App.java do?"
model    please run read_file with path=App.java      stop = TOOLS
program  runs the tool, adds the result to the list
model    "It prints a greeting."                      stop = DONE
```

The model never opens a file. It writes a request, and the program decides what to do with it.
The `stop` value says why the model stopped writing, and that alone decides what happens next:

- `DONE` returns the answer.
- `TOOLS` runs the tools and goes round again.
- Anything else ends the run. If a reply was cut short, its tool requests may be incomplete, so
  they are never run.

Two details are easy to miss:

- **Errors go to the model.** If a file does not exist, `runTool` sends that message back as a
  result, and the model tries something else. An exception here would end the run over a typo.
- **Limits are not optional.** The model decides when it is finished, so `Limits` stops one that
  never does.

## 3. The tools: `tools/`

A tool is a description plus a method. The model only sees the description, so `ToolSpec` is
really a piece of prompt: it is how the model knows when to use the tool.

Tools return limited amounts of text. Everything they return stays in the conversation and is sent
again with every later call, so a huge file would cost money over and over.

## 4. The safety rules: `tools/Workspace.java`

The model chooses the paths, and text inside a project file could try to talk it into choosing a
bad one. So safety cannot depend on the instructions. It has to be code:

- Every path is turned into its real location first, which undoes `..` and links. Only then is it
  compared with the project folder.
- Secrets are refused by name, even inside the project.

`WorkspaceTest` lists the tricks this has to survive. It is worth reading.

## 5. The real model: `model/ClaudeModel.java`

This only translates between our types and Anthropic's. Two parts deserve a look:

- **The original reply goes back unchanged.** Claude's replies can hold hidden reasoning that it
  needs back exactly as sent. That is what `Reply.original` is for.
- **Caching.** Each call repeats the whole conversation. With `cacheControl`, Claude charges much
  less for the part it has seen before. You can see this in the "from cache" number as a run
  goes on.

`Provider.java` lists who can run the model. OpenRouter and Ollama copied Claude's message format,
so the same class can talk to them. Neither the loop nor the tools know which one is in use.

### The same thing without a library: `model/GeminiModel.java`

Google has its own format, so Gemini needs its own class. It sends the web request itself, which
makes it the best place to see that a model call is only JSON going out and JSON coming back. Two
differences from Claude show why `Model` hides the details:

- Claude says it stopped *because* it wants tools. Gemini just says `STOP`, so we look for tool
  requests in the reply.
- Claude matches a result to a request by id. Gemini also needs the name of the tool.

Both want their earlier replies back unchanged. Gemini signs its tool requests and rejects a
conversation where a signature is missing.

## 6. Testing without a model: `model/ScriptedModel.java`

`Model` is an interface, so the tests swap in a stand-in with prepared replies. That checks the
*harness*: limits, errors and safety. It says nothing about whether the *agent* gives good answers.
That is what evals are for, and they arrive in stage 2.

## Try it yourself

1. Run with `--demo --trace` and match each printed line to a line in `Agent.run`.
2. Ask a real question with `--max-calls 2`. What happens, and which line does it?
3. Write a `count_lines` tool. Copy `ListFiles`, change it, and add it to the list in `Main`. You
   will not need to touch the loop.
