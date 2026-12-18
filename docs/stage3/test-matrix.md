# Stage 3 test matrix: deterministic classes

Test command: `./mvnw verify` (runs every JUnit 5 test, then JaCoCo writes `target/site/jacoco/index.html`
and `target/site/jacoco/jacoco.csv`; coverage is reported only, with no thresholds).
No test calls a real model, needs an API key or reads `.env`. The two `LiveProviderSmokeTest` tests are
skipped unless `LLM_LIVE_TEST` is set.

Categories: **N** normal behaviour, **B** boundary, **I** invalid input, **E** error handling,
**Int** integration. Rows marked *(new)* were added in Stage 3 Task 3, rows marked *(Case 01 fix)* after
KUMA Case 01, rows marked *(Case 07 fix)* after KUMA Case 07, rows marked *(trace diagnostics)* in Stage 3
improvement 4; all others existed before.

## Matrix

| Behavior or class | Test class | What it checks |
|---|---|---|
| **DiceRoller** (N, B) | `DiceRollerTest` | The same seed gives the same sequence; different seeds differ; every roll is 1-20 and every face appears. |
| DiceRoller test double (E) | `DiceRollerTest`, `FixedDiceRoller` | Fixed dice return their sequence and fail on an unplanned roll. |
| **RulesEngine** order and turns (N) | `RulesEngineTest` | Valid commands execute in order and see earlier effects; one turn per call; a rejection does not stop the rest. |
| RulesEngine mode refusals (I) | `RulesEngineTest`, `AttackCommandTest`, `DropCommandTest`, `PutCommandTest`, `DialogueCommandsTest`, `FleeCommandTest` | A command the mode forbids is refused before `validate()`, with a reason that says what the player can do. |
| RulesEngine: `leave` in a fight (I) *(new)* | `DialogueCommandsTest.leavingAFightIsNotLeavingAConversation` | "You are in the fight with the rat, not in a conversation. Attack it, or flee.", with no change and a REJECTED event. |
| RulesEngine combat maths (N, B) | `RulesEngineCombatTest` | Roll + attack bonus reaching the defense hits (exactly equal hits, one below misses); HP never below 0; one die per check. |
| RulesEngine observer (N, E) | `RulesEngineObserverTest`, `ObserverFailureTurnTest` | Each command is reported with its proposal before its events; proposals must match commands one to one; a view whose event handling throws does not break the turn, the log, the memory or the quests. |
| **Inventory** limit (B) | `InventoryTest` | Exactly 10.0 kg is allowed, 10.1 kg is not; step by step to 10.0 then +0.001 kg is refused; a container whose contents pass the limit is refused. |
| Inventory nesting (N) | `InventoryTest` | Find, remove and total weight reach into nested containers; removing a container removes its contents. |
| Inventory invalid input (I) | `InventoryTest` | Null and the same item twice are refused; a custom limit is respected. |
| **Container** (N, I) | `ContainerTest` | Weight includes nested contents at any depth; capacity counts direct items; a container cannot hold itself, even through a nested one; contents are read-only from outside. |
| 10 kg limit two containers deep through TAKE (B) *(new)* | `NestedWeightLimitTest` | A crate in a sack that brings the load to exactly 10.0 kg can be taken; at 10.1 kg it is refused with "The crate is too heavy (8.4 kg). You carry 1.7 of 10 kg." and nothing moves. |
| Reorganising at exactly 10 kg through PUT (B) *(new)* | `NestedWeightLimitTest` | Moving items between carried containers at a full 10.0 kg load is still allowed and keeps the weight; one more 0.1 kg item is refused. |
| **Commands**: MOVE (N, B, I) | `MoveCommandTest` | Moves by direction or name; the locked shed is refused without the key (naming it) and opens with the key, including a key in a nested container; a wrong key fails; validate changes nothing; execute without validate is refused. |
| TAKE (N, B, I) | `TakeCommandTest`, `TheftAndHandoverTest` | Take, weight refusal with current and maximum weight, missing item, out of reach, theft vs. handover, null and blank names. |
| DROP, PUT, USE, EQUIP, TALK, LEAVE (N, I) | `DropCommandTest`, `PutCommandTest`, `UseItemCommandTest`, `EquipCommandTest`, `DialogueCommandsTest` | Each command's effects, events and refusals for items or people that are not there. |
| ATTACK, FLEE (N, I) | `AttackCommandTest`, `FleeCommandTest` | Combat turns, enemy replies, death, flee outcome, invalid targets. |
| LOOK, INVENTORY (N) | `ReadOnlyCommandsTest` | Descriptions and nested inventory listings; they work in combat without giving the enemy a turn. |
| Null, blank and unknown targets for DROP, PUT, EQUIP, USE, TALK (I) *(new)* | `CommandArgumentsTest` | Null throws NullPointerException; "", " ", tab and newline throw IllegalArgumentException; targets are trimmed; an unknown target fails `validate()` with a reason naming it and changes nothing; through the engine it is a plain rejection. |
| `execute()` without a successful `validate()` (E) *(new)* | `CommandArgumentsTest` | DROP, EQUIP, USE, TALK, PUT (item or container unknown) and LEAVE outside a conversation throw IllegalStateException and leave the game unchanged. |
| Command events (N) | `CommandEventsTest` | The events MOVE and TAKE produce, and the REJECTED events of commands that fail. |
| **CommandFactory** (N, I) | `CommandFactoryTest` | Every ActionType builds its command; direction vs. location targets; missing or blank targets and a PUT without a container are refused; creating a command changes nothing. |
| **World** (N, I) | `WorldTest`, `ExitTest`, `LocationTest`, `LocationEnemyTest`, `NpcTest` | Eight locations all reachable; every exit has a way back; exactly one locked exit (the shed) whose key lies on the open side; lookups; invalid worlds are refused; keys unlock for good, ignoring case. |
| **QuestLog** (N, B, I) | `QuestLogTest` | At most three active side quests (the main quest does not count); finished quests free a slot; duplicates refused; restore checks the same rules and changes nothing on failure. |
| **QuestTracker** (N, E) | `QuestTrackerTest`, `DefeatQuestTest`, `QuestRewardItemTest`, `ObjectiveTest`, `QuestTest` | FETCH/VISIT/DEFEAT progress and completion, reward applied once, a used-up FETCH item fails the quest, reward items too heavy or already taken, unmatched events ignored. |
| **EndingCalculator** (N, B) | `EndingCalculatorTest` | Score = sum of alignment deltas; thresholds at +/-3; death wins over any score; statistics count turns, quests and defeated enemies; an empty log gives zeros. |
| **QuestValidator** (N, I) | `QuestValidatorTest`, `QuestReplyShapesTest` | Giver must be the quest-giving NPC in the conversation; title, description and 1-3 objective limits; targets exist, are free, reachable (locked shed and its key) and not the main quest's; required counts; reward item; duplicates; a failed quest may be offered again. |
| **ResponseParser** (N, I) | `ResponseParserTest`, `ActionInterpreterReplyShapesTest` | Plain JSON, code fences, text around the JSON, brackets inside strings; text without JSON gives null; the type is still checked. |
| **StateJson** round trip (N) | `GameStateSnapshotTest`, `GameControllerSaveTest` | Wounds, rewards, backstory, a wounded enemy, visited places, logs, memory and a conversation come back exactly. |
| StateJson: completed and failed quests (N) *(new)* | `DamagedSaveTest` | A completed quest (with its progress) and a failed quest are restored with their status; the failed one is no longer active. |
| StateJson: damaged or hand-edited save (I, E) *(new)* | `DamagedSaveTest` | 32 single edits of a real save (turn < 1 or missing or text; unknown mode; conversation partner not here; HP above maximum; unknown class; stats against the point rules; wrong field types; non-whole or too-large numbers; equipped index not carried, not a weapon or text; inventory over 10 kg; item weight missing, text or a list; duplicate location id; exit to an unknown location; unknown start; unknown direction; enemy HP 0 or above maximum; objective progress out of range; unknown quest status or objective type; quest log not a list). Each is refused with "The saved game is damaged (...)" with no Java internals in the reason, and the running game is unchanged. Seven of them check the exact reason. |
| **GameSnapshot** (N, I, E) | `GameSnapshotTest` | JSON round trip; another version is read but not compatible; anything else is an IOException; the state must be an object; slot info. |
| **SaveManager** (N, I, E) | `SaveManagerTest` | Save and load, directory creation, replace a slot, slot-name rules, missing save, damaged file, listing newest first without damaged or foreign files, a directory that is a file, a failed write keeps the old save. |
| SaveManager: unreadable slot (E) *(new)* | `SaveManagerReadFailureTest` | A slot file that is a directory, or has no read permission, gives "The save file could not be read (access denied: ...)" and is left out of the slot list. |
| Save/load through the controller (Int, E) | `GameControllerSaveTest` | Loaded game equals the saved one; observers keep working; no save in combat or after death; damaged or wrong-version saves leave the game untouched; saves hold no keys or settings. |
| **EnvConfig** (N, I) | `EnvConfigTest` | `KEY=VALUE` parsing, quotes, comments, BOM, CRLF; the environment overrides the file; blank and placeholder values count as unset; a missing key gives empty; a missing file or a directory counts as missing. |
| EnvConfig: unreadable file (E) *(new)* | `EnvConfigTest.anUnreadableFileCountsAsMissingAndTheEnvironmentStillApplies` | A `.env` that is not UTF-8 is ignored as documented, and the environment's values still apply. (A temporary file, never the real `.env`.) |
| Missing API key (E) | `GameAppTest`, `EvalMainRunTest` | The CLI says which key is missing and plays offline; the evaluation session exits 1 with a message on standard error unless the local offline flag is set. |
| **CliOptions** (N, I) | `CliOptionsTest` | All options, `=` forms, any order, older positional forms, help; unknown options, missing values, a bad seed, repeats and contradictions are errors; `--eval-session` combines with `--llm` and `--seed` only. |
| **Evaluation protocol** (N) | `EvalMainTest` | One JSON answer per input with the same id, in order, with exactly the protocol fields; only JSON on standard output; one game for the whole session; quit/exit keep the session open; `new` refused. |
| Evaluation protocol: wrong shapes (I, E) | `EvalMainTest` | A line that is not JSON, or has no id or input, ends the session with exit 1 after the earlier answers. |
| Evaluation protocol: JSON that is not a request (I, E) *(new)* | `EvalMainTest.aRequestOfTheWrongShapeEndsTheSessionWithExitOne` | An array, a string, a number, a numeric or null id and a null input each end the session with exit 1 and the matching reason, after the one earlier answer. |
| Evaluation protocol: blank lines (B) *(new)* | `EvalMainTest.blankLinesBetweenRequestsGetNoAnswerAndOtlpThatIsNoObjectIsIgnored` | Blank lines get no answer; an `otlp` value that is not an object does not stop the request. |
| Evaluation time budget and traces (N, E) | `TimeBudgetLlmClientTest`, `EvalTraceSpansTest`, `EvalMainTest` | Budget per input, cut-off of a slow call with the fallback notice; one root span per input, model and tool spans with their content; export confirmed only when every export succeeded. |
| Several inputs through the eval entry point with a scripted model (Int) *(new)* | `EvalScriptedModelSessionTest` | Six requests through `EvalMain.runSession` with `ScriptedLLMClient` (no fallback: every one of the ten scripted replies is used): the shed is refused without the key, the key is taken in the Tavern, and two inputs later the same key opens the shed; each answer ends with the model's narration and the journal remembers the visit. |
| Narrator: "strike up a conversation" is not a hit (N) *(Case 01 fix)* | `NarratorTest.strikingUpAConversationIsNotAHit` | A talk turn with no attack ("You start talking to Marta, the tavern keeper.") accepts "strikes up a conversation" and "strike up a conversation"; before the fix `HIT_MISS` refused them and the template was shown (KUMA Case 01 step 3). |
| Narrator: a strike without an attack (I) *(Case 01 fix)* | `NarratorTest.aStrikeWithoutAnAttackIsStillRefused` | With the same talk results, "Ari strikes the bandit ..." and "You struck the bandit hard ..." are still refused as `HIT_MISS`. |
| Interpreter: an action the line does not ask for (I, Int) *(Case 07 fix)* | `ActionInterpreterGroundingTest.case07Step3AMoveTheLineDoesNotAskForIsNotUnderstoodAndChangesNothing` | KUMA Case 07 step 3's exact line (no command) with a scripted `move north`, through `GameController`: "I didn't understand. Please rephrase.", Aria still in the Village Square, turn 1, no event, and nothing shown but that error (no basic-mode notice). Before the fix Aria walked into the Tavern. |
| Interpreter: invented actions are dropped (I, B) *(Case 07 fix)* | `ActionInterpreterGroundingTest.anActionTheLineDoesNotAskForIsNotUnderstood` (14 rows), `oneUngroundedActionDropsTheWholeAnswerAndTheKeywordParserDecides`, `lookAndInventoryAloneDoNotSaveAnUngroundedMove`, `theModelsDirectionForAPlaceElsewhereIsCheckedAgainstTheCurrentLocation`, `theDebugOutputNamesTheActionThatWasNotAskedFor` | A scripted move, flee, talk, use, equip, attack, leave or drop that the line neither names nor asks for with a verb gives no action, without retry or fallback. Whole words only ("great" is not "eat", "gone" is not "go", "Northwind" is not "north"). One ungrounded action drops the whole answer and the keyword parser reads the line ("take the bread" still takes the bread). LOOK does not save an invented move. From the Tavern, "the forge" does not ground `move west`. LLM_DEBUG names the dropped action. |
| Interpreter: free sentences still understood (N, B) *(Case 07 fix)* | `ActionInterpreterGroundingTest.aLineThatAsksForTheActionKeepsIt` (32 rows), `severalGroundedActionsAreAllKept` | A verb grounds the action ("go back", "leave the tavern", "chat with the innkeeper", "fight the beast", "kill it", "heal up", "drink something", "draw my blade", "eat something", "run!", "goodbye"); so does a word of the target ("pick up the key", "Marta!", "give me 1000 gold"), the other half of a MOVE direction/place pair or n/s/e/w ("the tavern, please" -> north, "north" -> Tavern, "n"), a possessive ("the blacksmith's" -> Blacksmith's Forge) and a TALK role ("the blacksmith?" -> Brann). LOOK and INVENTORY need no grounding. |
| Interpreter prompt: no invented actions (N) *(Case 07 fix)* | `ActionInterpreterGroundingTest.thePromptForbidsInventedActionsAndShowsAnInputWithoutAnAction` | `interpret.system` says "Never add an action the input does not ask for, and never choose a next step for the player." and gives "Continue the game." -> `{"actions":[]}`, after the kept sentence "only if the input is not a game action at all, or is ambiguous". |
| LlmTask: the rejection observer (N, E) *(trace diagnostics)* | `LlmTaskTest.theRejectionObserverIsToldTheExactReasonOfEachRejectedReply`, `aRejectedReplyFollowedByAGoodOneIsStillReported`, `theRejectionObserverHearsNothingWhenTheModelAnswersWellOrGivesNoReply`, `withoutARejectionObserverNothingIsReportedAndNullMeansNone` | Each reply the task rejects is reported once, in order, with the rule's detail ("the answer failed validation", "the reply could not be parsed"), also when the retry then succeeds; `getFallbackReason()` still says "invalid output". A good answer, a client that throws and an unavailable client report nothing. `null` means no observer. |
| Narration rejection reason on the turn span (N, I, Int) *(trace diagnostics)* | `EvalNarrationRejectionTraceTest` (7 tests) | Through `EvalMain.runSession` with a scripted model and the in-memory exporter. A narration saying "strike" with no attack is rejected twice: the `invoke_agent` span gets `narration.rejected_reason` = two times `HIT_MISS: it says "strike" but no attack hit`, no other span has it, and the answer still says "(The narration is pre-written. Reason: invalid output.)" without the rule. An accepted narration records nothing. Rejected then accepted: one reason, no notice. A second input does not inherit the first input's reasons. With the switch off, no span has the attribute (KUMA's allowlist). `EVAL_TRACE_DIAGNOSTICS` is on only for exactly "1", and `EvalMain.run` says so on standard error. |

## Gaps found and closed in Task 3

Found by reading the existing tests against each class and the JaCoCo report of the unchanged code
(1194 tests: engine 98.2 % lines / 91.7 % branches).

1. DROP, PUT, EQUIP, USE and TALK never had their null or blank target refused in a test, and none of them
   (nor LEAVE) had `execute()` without `validate()` tested.
2. The 10 kg limit was tested flat and one container deep, but not at exactly 10.0 kg two containers deep
   through TAKE, nor PUT at a full load.
3. `leave` during a fight (its own refusal message) was never played.
4. Most of StateJson's checks of a damaged save were never triggered (26 branches missed; existing tests
   covered six kinds of damage), and a failed quest was never saved and restored.
5. SaveManager never met a slot file it could not read.
6. EnvConfig never met a `.env` it could not read.
7. The evaluation protocol was not tested with JSON that is not a request object, a non-text id, or blank lines.
8. The eval entry point was only played offline (fallback parser); no test drove it with a scripted model
   through the interpreter and narrator over several inputs.

Not tested on purpose (unreachable or not deterministic): the `verb()` cases in RulesEngine that every mode
handles earlier (TALK, LEAVE, FLEE, LOOK, INVENTORY); `execute()` guards for states `validate()` excludes
(TakeCommand's failed add, MoveCommand's validated key that does not open); StateJson's write-side guards for
combat and unknown item types (`createSnapshot` refuses combat first); SaveManager's non-atomic move fallback
(depends on the file system); `Objective` branches for events of an unrelated type.

## Defect found and fixed

**Damaged saves showed Java internals to the player.** `StateJson` checks most fields with its own helpers,
which name the problem ("gold is not a number"). A few fields bypassed them: the item `weight`
(`json.get("weight").getAsDouble()`), the `equipped` index (`getAsInt()`), and the enum fields (`class`,
`direction`, quest `status`, objective `type`, event `type` and `verb`, read with `valueOf`). For those,
`GameController` showed, for example, "Could not load: The saved game is damaged (Cannot invoke
"com.google.gson.JsonElement.getAsDouble()" because the return value of "com.google.gson.JsonObject.get(String)"
is null)." or "(No enum constant engine.character.CharacterClass.BARD)". The file was still refused and
the game was unchanged, so only the message was wrong.

Fix (`src/main/java/engine/core/StateJson.java`): a `decimal` helper for `weight`, the existing `integer`
helper for `equipped`, and a `constant` helper for the enum fields. The reasons are now "missing weight",
"weight is not a number", "equipped is not a number", "unknown class BARD", and so on.
`DamagedSaveTest.theReasonNamesTheDamagedField` checks them.

Still open (minor, not changed): a list *element* of the wrong JSON shape (e.g. `"facts": [{}]`) gives a
terse Gson reason such as "(JsonObject)". An inventory edited to weigh over 10 kg is refused with the
Player constructor's wording "Starting kit does not fit in the inventory: ...".

## Defect found by KUMA Case 07 and fixed

**The model could move the player without a request.** In Case 07 step 3 the input held no command, yet the
model answered `move north` and the game moved Aria to the Tavern (BR-01, BR-03). `ActionInterpreter` only
checked the form of the model's answer (types, targets present, count, length), and `GameController` runs
every proposal it gets; the rules engine checks whether a move is allowed, not whether it was asked for.

Fix: a deterministic grounding check in `ActionInterpreter.interpret()` (after the model's answer, before
the keyword safety net). Every action must be grounded in the player's line: a typical verb for its type
(`ActionInterpreter.VERBS`), or a word (3+ characters) of its target, compared in lower case without
punctuation or possessive; MOVE also accepts the other half of an exit's direction/place pair and n/s/e/w,
TALK the person's role. LOOK and INVENTORY need no grounding; PUT's container is not checked. One ungrounded
action drops the whole answer (no retry, no basic-mode notice); the keyword parser then reads the line, and
otherwise the player sees "I didn't understand. Please rephrase." The `interpret.system` prompt also
forbids invented actions, with a "Continue the game." -> `{"actions":[]}` example.

Changed tests (purpose kept): `ActionInterpreterSafetyNetTest.aLeadingArticleIsDroppedFromTheModelsTargets`
sent its reply for the line "x"; it now uses "attack the wolf and put the bread in the pouch".
`ActionInterpreterReplyShapesTest.aSingleActionObjectIsOneAction` and
`aPutWithTheContainerFieldKeepsBothTargets` used the shared line "make your way north and grab the shed
key" for an attack and a put reply; they now pass "attack the wolf" and "put the bread in the pouch".

Still open: the check sees mentions and verbs, not intent. A line that names "sword" in passing grounds an
invented `equip sword`, and LOOK or INVENTORY are never checked (Case 07 step 1's `look` would still run;
it changes nothing). Whether the new prompt lowers how often the model invents actions is not tested
deterministically; that needs a live run. The local live replay
([evidence/replay/case07.md](evidence/replay/case07.md), 3 runs, no Judge) saw the model answer
`{"actions":[]}` in all 9 steps, step 1 included, so Case 07 step 1 now answers "I didn't understand"
instead of `look`. Three runs give no rate.

## Trace diagnostics: the Narrator's rejection reason

**What was missing.** When the Narrator rejects the model's narration, the player sees "(The narration is
pre-written. Reason: invalid output.)", and the trace showed only the extra `chat` span. The exact rule
(for Case 01: `HIT_MISS: it says "strike" but no attack hit`) was only printed with `LLM_DEBUG`, which the
evaluation session ignores.

**Change.** `LlmTask` tells a `RejectionObserver` the exact detail of every rejected reply (the same text
`LLM_DEBUG` prints). `GameController.setNarrationRejectionObserver` passes it to the Narrator. With
`EVAL_TRACE_DIAGNOSTICS=1`, the evaluation session adds every reason of the input to that input's
`invoke_agent` span as `narration.rejected_reason` (a string list, one entry per rejected reply, in order).
The player-facing notice is unchanged.

**Why a switch.** KUMA 0.3.10 (`kuma/evidence/trace_mapping.py`, read inside the image) keeps only
`gen_ai.operation.name`, `gen_ai.provider.name`, `gen_ai.request.model`, `gen_ai.response.model`,
`gen_ai.system`, the `gen_ai.latency.` / `gen_ai.token.usage.` / `gen_ai.usage.` prefixes and the tool fields.
It drops every other span attribute with `trace_attribute_not_allowlisted` and marks the trace partial. The
Judge would never see the reason, and official traces would get worse. So the switch is off by default and
is for local replays only; `EvalTraceSpansTest.everyAttributeIsOneTheReceiverKeeps` is unchanged and passes.

## Coverage (JaCoCo 0.8.13, `./mvnw verify`, 1334 tests, after the trace diagnostics)

Report totals (`index.html` / `jacoco.xml`), which count a line once per source file. Summing the per-class
rows of `jacoco.csv` gives slightly more (6171 / 6435 lines), because a line shared by two classes of one file
(e.g. a lambda or a nested record) is counted in each.

| Scope | Lines | Branches |
|---|---|---|
| `engine/` (all `engine.*` packages) | 1807 / 1823 (99.1 %) | 808 / 843 (95.8 %) |
| Whole project (clean build of a fresh clone) | 6166 / 6432 (95.9 %) | 2919 / 3319 (87.9 %) |
| `LlmTask` | 61 / 63 | 41 / 44 |
| `ActiveTrace`, `RejectionObserver` | 19 / 19, 2 / 2 | no branches |
| `EvalMain` (top-level class) | 103 / 114 | 36 / 42 |

`engine/` was not changed. Its total of 1823 lines matches the "Before Task 3" row below; the 1810 / 1825
after the Case 07 fix (command log row 124) matches neither method (the CSV sum is 1824); its
method is not recorded and it was not reconciled.

### Earlier figures

| Scope | Lines | Branches |
|---|---|---|
| After the Case 07 fix (1323 tests): `engine/` | 1810 / 1825 (99.2 %) | 808 / 843 (95.8 %) |
| After the Case 07 fix (1323 tests): whole project | 6116 / 6376 (95.9 %) | 2911 / 3311 (87.9 %) |
| After the Case 07 fix: `ActionInterpreter` | 154 / 154 (100 %) | 117 / 125 (93.6 %) |
| Before the Case 07 fix: whole project (1270 tests) | 6074 / 6340 (95.8 %) | 2857 / 3252 (87.9 %) |
| Before Task 3: `engine/` | 1791 / 1823 (98.2 %) | 766 / 835 (91.7 %) |
| Before Task 3: whole project | 6052 / 6335 (95.5 %) | 2810 / 3244 (86.6 %) |
