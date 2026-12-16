# AI Game Master (EECS 3311, Stages 1-3)

The EECS 3311 AI Game Master, built in three stages. Stage 1 is the design. Stage 2 is the implementation: a working GUI and CLI, 12 features, 10 design patterns, and a real LLM with offline fallbacks. Stage 3 evaluates the game as an AI agent with KUMA: deterministic JUnit tests, 10 official KUMA Cases with my analyses, one fix and a retest.

## Reports

- [Stage 1 design report](docs/AI-Game-Master-Stage1-Design-Report.pdf)
- [Stage 2 report](docs/stage2-report.pdf)
- [Stage 3 report](docs/stage3-report.pdf)
- [Stage 3: ten KUMA case analyses](docs/stage3/analysis/README.md)
- [Stage 3: KUMA evidence](docs/stage3/evidence/README.md)
- [Stage 3: KUMA evaluation](#stage-3-kuma-evaluation) (how to run the tests and the KUMA scripts, below)

## Demo videos

- CLI demo: https://www.youtube.com/playlist?list=PLG8hyW-V3VQU
- GUI demo: https://www.youtube.com/playlist?list=PLdlqte1I3O9U

Timestamps for each feature are in the report.

**Report:** [docs/stage2-report.pdf](docs/stage2-report.pdf)

A text adventure for EECS 3311 (York University) in which a language model acts as the game master. The rule of the design is **"the LLM proposes, the engine decides"**: the model reads the player's words, voices the NPCs, offers side quests, keeps the story memory, writes the backstory and the epilogue, and narrates each turn, but a deterministic rules engine checks and executes every action that changes the game. Every AI feature has an offline fallback (a keyword parser, pre-written lines or a template), so the game is fully playable without a key or a network. It runs in a terminal (CLI) and in a Swing window (GUI) that share one controller.

**Author:** Hossein Gorji (221396551)

| Stage | Description                          | Status      |
| ----- | ------------------------------------ | ----------- |
| 1     | Design (UML, patterns, traceability) | Done        |
| 2     | Implementation                       | Implemented |
| 3     | Testing and validation               | Planned     |

The design is in [`docs/`](docs/): the Stage 1 [design report (PDF)](docs/AI-Game-Master-Stage1-Design-Report.pdf) and the UMLet diagrams in [`docs/diagrams/`](docs/diagrams/), which were updated to match the final Stage 2 code.

## 1. Requirements

- Java 17 or newer (`java -version`).
- Maven is not needed: the Maven Wrapper `./mvnw` is included and downloads Maven on first use.
- `mvnw.cmd` (Windows) is included but untested. The commands below are for macOS and Linux.

Run every command from the repository root: the game reads `.env` and writes `saves/` in the current directory.

## 2. Setup

```bash
cp .env.example .env
```

Then edit `.env` on your machine and replace the placeholder of the provider you use with your own key:

```
LLM_PROVIDER=deepseek
DEEPSEEK_API_KEY=<your DeepSeek key>
GROQ_API_KEY=<your Groq key>
```

- **DeepSeek is the default provider** (model `deepseek-flash`). For **Groq**, set `LLM_PROVIDER=groq` and `GROQ_API_KEY` (model `openai/gpt-oss-20b`).
- `LLM_API_KEY` is used for either provider when its own key is not set.
- `DEEPSEEK_MODEL` and `GROQ_MODEL` override the model, for example `GROQ_MODEL=openai/gpt-oss-120b`. Left blank or commented out, the default is used. An unknown model makes each call fail with `HTTP 404 (model <model> not found; set GROQ_MODEL)`, or `set DEEPSEEK_MODEL` with DeepSeek.
- A value left as `YOUR_LOCAL_API_KEY_HERE` (the placeholder in `.env.example`) counts as not set.
- **Real environment variables override `.env`.** If `GROQ_API_KEY` or `DEEPSEEK_API_KEY` is exported in your shell (for example from an old session or your shell profile), that value is used instead of the one in `.env`. If you see `HTTP 401 (API key rejected)`, check for one and remove it, for example `unset GROQ_API_KEY`.
- **Without any key the game still runs**, in offline mode: typed commands go through a keyword parser and every AI feature uses its deterministic fallback. The game prints which key is missing at start-up.

## 3. Running

The CLI (the default):

```bash
./mvnw -q compile exec:java                          # provider from .env (LLM_PROVIDER, else deepseek)
./mvnw -q compile exec:java -Dexec.args=deepseek     # DeepSeek for this run
./mvnw -q compile exec:java -Dexec.args=groq         # Groq for this run
./mvnw -q compile exec:java -Dexec.args=offline      # no model at all
```

The GUI: the first argument is `gui`, optionally followed by the provider.

```bash
./mvnw -q compile exec:java -Dexec.args=gui
./mvnw -q compile exec:java -Dexec.args="gui deepseek"
./mvnw -q compile exec:java -Dexec.args="gui groq"
./mvnw -q compile exec:java -Dexec.args="gui offline"
```

There is no `cli` argument: any word other than `gui` is read as the provider, and an unknown provider plays offline. Without a display, `gui` prints a message and starts nothing; use the CLI instead. The window title shows the provider and model in use, or `offline`.

### Standalone CLI

`./mvnw -q package` runs the tests and builds one runnable jar, `target/ai-game-master.jar`, with Gson inside. It is started with `java -jar` from the repository root (it reads `.env` there, like the commands above).

```bash
./mvnw -q package
java -jar target/ai-game-master.jar --llm offline --seed 42 --input examples/task.txt
java -jar target/ai-game-master.jar --llm deepseek --input examples/task.txt
```

| Option                          | What it does                                                                                     |
| ------------------------------- | ------------------------------------------------------------------------------------------------ |
| `--llm deepseek\|groq\|offline` | The LLM provider. Default: `LLM_PROVIDER` from `.env`, else `deepseek`.                          |
| `--input <file>`                | Reads every line the player would type from the file instead of the keyboard.                    |
| `--seed <number>`               | Fixes the dice seed, so the same file gives the same rolls (and, offline, the same output).      |
| `--gui`                         | Starts the GUI (same as `gui`). Cannot be combined with `--input`.                               |
| `--help`                        | Prints the options and an example, exits with 0.                                                 |

An input file has one line per thing the player types: the name, the class, an empty line to accept the backstory, then commands. Each line is echoed after its prompt (`> go north`), so the output reads as a transcript. Other empty lines and lines starting with `#` are skipped; at the end of the file the game quits as if `quit` was typed. `examples/task.txt` plays the main quest as a warrior: take the shed key, equip the sword, go to the Bandit Camp, attack the bandit leader (spare attacks after he dies are just refused) and take the village relic. With `--llm offline --seed 42` it reaches the ending. With DeepSeek the same commands go through the model, so the wording differs from run to run; a key must be set in `.env`, otherwise the game says so and plays offline.

Piping still works: `java -jar target/ai-game-master.jar offline < examples/task.txt` plays the same file without the echo (`#` lines are skipped there too). The older forms (`gui`, `groq`, `deepseek`, `offline`, `gui groq`) work with the jar as well, for example `java -jar target/ai-game-master.jar gui groq`.

Exit codes: 0 after a normal end (and for `--help`); 2 for an unknown option, a missing or invalid value, or an input file that is missing or cannot be read, with the reason on standard error.

## 4. Playing

Character creation: the CLI asks for a name and a class (`warrior`, `rogue` or `mage`, with preset stats 5/3/2, 2/6/2 and 2/3/5). The GUI has a name field, a class box and stat sliders (10 points, each stat 1 to 8). Then a backstory is shown. Your quest is to recover the village relic from the bandit leader.

| What                    | CLI                                                                  | GUI                                                                   |
| ----------------------- | -------------------------------------------------------------------- | --------------------------------------------------------------------- |
| Any action              | type it, e.g. `go north`, `take shed key and go south`               | type it in the field under the story panel                            |
| Move                    | `go north`, `go to the tavern`                                       | click a neighbouring place on the map                                 |
| Items                   | `take`, `drop`, `use`, `equip`, `put bread in pouch`, `inventory`    | Take (items here), Use, Equip, Drop (inventory tree)                  |
| Look around             | `look`                                                               | the story panel shows each place on arrival                           |
| Backstory               | `regenerate` (or `again`) for another; Enter (or `start`) to begin   | Generate Backstory, then Regenerate or Start                          |
| Talk                    | `talk to Marta`                                                      | Talk to <name> buttons under the map                                  |
| In a conversation       | everything you type is said to the person; `leave`, `bye`, `goodbye` end it | Say field and Leave in the dialogue panel                     |
| Quest offer             | `accept` or `decline`                                                | Accept or Decline on the quest card (typing also works)               |
| Fight                   | `attack wolf`                                                        | type it; then Attack in the combat panel                              |
| Flee                    | `flee`                                                               | Flee in the combat panel                                              |
| Save                    | `save <name>` (asks yes/no before overwriting; not during combat)    | Game > Save...                                                        |
| Load                    | `load <name>`; `saves` lists the saves                               | Game > Load..., or Load Game... on the start and end screens          |
| New game                | `new` (only after the ending)                                        | Game > New Game, or New Game on the end screen                        |
| Map and quests          | `map`, `quests`                                                      | the Map panel and the Quests tab                                      |
| Journal (story so far)  | `journal`                                                            | the Journal tab                                                       |
| Event history           | `history`, `history combat` (also `movement`, `item`, `dialogue`, `quest`, `rejected`) | the Event log tab with its filter                   |
| Help and quit           | `help`, `quit` (or `exit`)                                           | type `help` in the input field; Game > Quit                           |

Saves are JSON files in `saves/<name>.json` in the current directory. A save name is 1 to 32 letters, digits, `-` or `_`, stored in lower case. The save format is version 2; a save in another format is refused with a message and the current game is left as it was. The game ends when the main quest is completed or the player dies; the end screen shows the ending type, the epilogue and statistics.

## 5. Features

| ID  | Feature                        | What it does                                                                     | Main classes                                         |
| --- | ------------------------------ | -------------------------------------------------------------------------------- | ---------------------------------------------------- |
| F01 | Character creation             | Name, class and stats; AI backstory with Regenerate, class template offline      | `CharacterFactory`, `BackstoryWriter`                |
| F02 | Natural-language actions       | Typed text becomes actions; the engine checks them; keyword parser offline       | `ActionInterpreter`, `OfflineFallbackParser`, `RulesEngine` |
| F03 | NPC dialogue                   | NPCs answer in character; secrets are kept; side effects go through the engine   | `NpcDialogueAgent`, `DialogueMode`                   |
| F04 | Combat and narration           | d20 plus stats decide every attack and flee; the AI narrates the real results    | `AttackCommand`, `FleeCommand`, `Narrator`           |
| F05 | Inventory                      | Nested containers, a 10 kg weight limit, take, drop, put, use, equip             | `Inventory`, `Container`                             |
| F06 | World navigation and map       | Eight locations in two regions, a locked door, a map of visited places           | `World`, `MoveCommand`, `MapPanel`                   |
| F07 | AI quest generation            | Side quests built only from real things, validated, template quest as fallback   | `QuestGenerator`, `QuestValidator`                   |
| F08 | Quest tracking                 | Events advance objectives; rewards are granted on completion                     | `QuestTracker`, `QuestLog`                           |
| F09 | Story memory and journal       | Key facts kept, older events summarized, memory added to prompts                 | `MemoryManager`, `StoryMemory`, `MemorySummarizer`   |
| F10 | Save and load                  | Full game state as versioned JSON, not during combat                             | `GameSnapshot`, `SaveManager`                        |
| F11 | Event log and history          | Every event with turn and time, filterable                                       | `EventLog`, `GameEventBus`                           |
| F12 | AI ending                      | Ending type from the player's choices; AI epilogue within that type              | `EndingCalculator`, `EndingWriter`                   |

## 6. Design patterns

| Pattern               | Classes                                                                                                   |
| --------------------- | --------------------------------------------------------------------------------------------------------- |
| Factory Method        | `CharacterFactory` with `WarriorFactory`, `RogueFactory`, `MageFactory`                                   |
| Command               | `GameCommand` and its commands (`MoveCommand`, `TakeCommand`, `AttackCommand`, ...); `CommandFactory` builds them, `RulesEngine` runs them |
| Composite             | `Item` (component), `Container` (composite), `Weapon`, `Consumable`, `KeyItem` (leaves); `Inventory` is the client |
| Observer              | `GameEventBus` (subject), `GameEventListener`; listeners `EventLog`, `QuestTracker`, `MemoryManager`, `CliGameView`, `SwingGameView` |
| State                 | `GameMode` with `ExplorationMode`, `CombatMode`, `DialogueMode`; `GameState` is the context              |
| Template Method       | `LlmTask` with `ActionInterpreter`, `Narrator`, `NpcDialogueAgent`, `QuestGenerator`, `MemorySummarizer`, `BackstoryWriter`, `EndingWriter` |
| Strategy              | `LLMClient` with `DeepSeekClient`, `GroqClient`, `ScriptedLLMClient` (offline)                            |
| Adapter               | `OpenAiCompatibleClient` adapts the JDK's `HttpClient` to `LLMClient`                                     |
| Facade, MVC           | `GameController` (controller and facade), `GameState` (model), `GameView`, `CliGameView`, `SwingGameView` (views) |
| Memento               | `GameSnapshot` (memento), `GameState` (originator), `SaveManager` (caretaker)                             |

## 7. Tests

```bash
./mvnw test        # or ./mvnw -q test for quiet output
```

The tests use a scripted client and fixed dice, so they need no network and no key. `./mvnw -q package` runs them too before it builds the jar; `GameAppCliTest` plays `examples/task.txt` offline to the ending. The two live provider checks in `LiveProviderSmokeTest` are skipped unless `LLM_LIVE_TEST=true` and a key are set, and then they call the real provider.

The Swing tests need a display (they keep the game window hidden; one shows the Load dialog briefly). On a machine without a display, or with

```bash
./mvnw test -DargLine=-Djava.awt.headless=true
```

they are skipped (not failed) and every other test runs.

## 8. Debugging

```bash
LLM_DEBUG=true ./mvnw -q compile exec:java
```

(or `LLM_DEBUG=true` in `.env`). Every failed model attempt is then described on standard error: the task, the attempt, the reason (for example `invalid output`, `LLM unavailable: timeout`, `LLM unavailable: HTTP 401 (API key rejected)`), the name of the rule a reply broke (for example `OBJECTIVE_TYPE`, `MAIN_QUEST`, `HIT_MISS`) and the model's raw reply. Requests, headers and keys are never printed. A call rejected with HTTP 401 or 403 is not retried.

Without debug output, a fallback is still reported in one line in the game, for example `(Basic-command mode: simple commands only. Reason: LLM unavailable.)`.

## 9. Known limitations

- The dice state is not saved, so the rolls after loading a save differ from the rolls the original game would have made.
- NPC secrets are stored in the save files in plain text, so anyone who opens a save can read them.
- NPC dialogue is only checked for revealed secrets and for well-formed side effects, not against the world's facts.
- The Narrator rejects invented capitalized names but does not catch invented lowercase nouns (such as "a golden amulet").
- Story-memory summaries are generated synchronously, during the turn that triggers them.
- DeepSeek (`deepseek-flash`) was tested live on Nov 9 for F01, F04, F07, F09 and F12. Thinking mode is disabled for DeepSeek requests, because otherwise long replies came back empty.
- With DeepSeek, the quest offered by Brann can fall back to a pre-written quest when the model repeats the main quest's objectives; the engine's checker rejects those, which is intended.
- `mvnw.cmd` (Windows) is untested.

## 10. Security

- `.env` is ignored by git (`.gitignore`); `.env.example` is committed and holds only placeholders.
- API keys belong only in your local `.env` (or your environment). Never put a key in `.env.example`, in code or in any other tracked file.
- The game never prints a key: not at start-up, not in notices, not in `LLM_DEBUG` output, not in the GUI.

## Stage 3: KUMA evaluation

Stage 3 evaluates the game as an AI agent with KUMA (kuma-defuzex 0.3.10). KUMA generates a three-step Case from our Agent Profile ([kuma/requirement.md](kuma/requirement.md)), plays it against the game inside Docker, and a hosted Judge reports `pass` or `issue`. The full setup (jar, image, local preflight) is in [kuma/README.md](kuma/README.md).

### Deterministic tests and coverage

```bash
env -u LLM_LIVE_TEST ./mvnw verify
```

This runs every JUnit 5 test with a scripted model and fixed dice (no network, no key, no `.env`), then JaCoCo writes `target/site/jacoco/index.html` and `target/site/jacoco/jacoco.csv`. Coverage is reported, not enforced. The two live provider checks stay skipped while `LLM_LIVE_TEST` is unset. The tests are listed by behavior and category in [docs/stage3/test-matrix.md](docs/stage3/test-matrix.md).

### Check the Agent Profile: `kuma/check_profile.sh`

```bash
kuma/check_profile.sh                        # check the profile inside the image (what a run sends)
kuma/check_profile.sh kuma/requirement.md    # check a file, e.g. a draft before rebuilding the image
```

It runs KUMA's own profile parser and section limits inside `java-agent-eval:course` with `--network none`, so nothing reaches KUMA and no credits are used. With no argument it also stops if the image's copy of the profile differs from `kuma/requirement.md` (rebuild the image). Exit 0: within the limits; 1: over a limit, invalid or stale image; 2: setup error.

### Run Cases: `kuma/run_cases.sh` (uses KUMA credits)

```bash
printf 'KUMA API key: '; IFS= read -rs KUMA_API_KEY; echo
printf 'DeepSeek API key: '; IFS= read -rs DEEPSEEK_API_KEY; echo
export KUMA_API_KEY DEEPSEEK_API_KEY LLM_PROVIDER=deepseek KUMA_MAX_STEPS=3
kuma/run_cases.sh 2              # run 2 official Cases (stops at 10 in total)
kuma/run_cases.sh 1 --retest     # run a Case after the 10 official ones, logged as "retest"
unset KUMA_API_KEY DEEPSEEK_API_KEY
```

The script first runs `check_profile.sh` and refuses offline mode. It then starts one `docker run` per Case, passes keys to Docker by name only, writes each Case's console output to `kuma/results/logs/`, and appends one row to [docs/stage3/run-log.csv](docs/stage3/run-log.csv). It stops at the first failed Case and never retries. `kuma/results/` stays local and is git-ignored.

### Results and documents

- [docs/stage3/analysis/](docs/stage3/analysis/README.md): summary, patterns and one analysis per official Case (`01.md` to `10.md`; `all.md` has them in one file). Six Cases got `issue` and four `pass`; we found an agent defect in Cases 01 and 07.
- [docs/stage3/evidence/](docs/stage3/evidence/README.md): the saved report and Case file of each official run and of the retest, the agent's answers, screenshots, and how the files were redacted.
- [docs/stage3/run-log.csv](docs/stage3/run-log.csv): every Case attempt, including the setup failure and the two retests without a report.
- [docs/stage3/command-log.md](docs/stage3/command-log.md): every Stage 3 command and its outcome.
- [docs/stage3/test-matrix.md](docs/stage3/test-matrix.md): the deterministic test matrix.
- [docs/stage3/agent-reference.md](docs/stage3/agent-reference.md): game detail that was cut from the Agent Profile to fit KUMA's section limits.

## Course

EECS 3311 Software Design, York University.
