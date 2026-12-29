# specloop

An open source tool that will take requirements, deliver tested code, and keep the two in step.
It is being built in stages, with its own small agent harness, so that every part can be
understood.

**Stage 1 of 7:** an agent that answers questions about a code folder. It can only read.

## Try it

You need Java 25. Maven comes with the project.

```bash
./mvnw package                                                      # build and run the tests
java -jar target/specloop.jar ask . "How does the loop end?" --demo   # free stand-in, no account
```

The stand-in shows the steps but cannot really answer. For real answers, sign in to the Claude
API. It is billed by use, separately from a Claude subscription.

```bash
ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart

java -jar target/specloop.jar ask . "How does the loop end?"
java -jar target/specloop.jar ask . "How does the loop end?" --model claude-haiku-5-5   # much cheaper
```

### Free models

Free models vary in quality, and one may choose tools badly or stop early where a stronger one
would not.

**Google Gemini** has a free plan. Create a key at
[aistudio.google.com/apikey](https://aistudio.google.com/apikey).

```bash
export GEMINI_API_KEY=your-key
java -jar target/specloop.jar ask . "How does the loop end?" --provider gemini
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
java -jar target/specloop.jar ask . "How does the loop end?" --provider openrouter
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
java -jar target/specloop.jar ask . "How does the loop end?" --provider ollama
```

### Limits

A run stops after 20 model calls or about $0.50, whichever comes first. Change that with
`--max-calls` and `--max-cost`. Add `--trace` to see everything the tools return to the model.

> The files the agent reads are sent to the model's provider. `.env` files, private keys and
> `.git` are never read, but check that you are happy to share the rest.

## Where things are

| Package | Responsibility |
| --- | --- |
| `harness` | The agent loop and its limits. Start with `Agent.java` |
| `model` | Talking to a language model: Claude, or the scripted stand-in |
| `tools` | What the agent can do, and the rules about which files it may see |
| `cli` | The command line |

[Walkthrough of stage 1](docs/stage-1.md)
