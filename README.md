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
