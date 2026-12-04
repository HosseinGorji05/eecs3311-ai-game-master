# Stage 3 command log

Every command run for Stage 3, with its outcome. No keys, tokens or `.env` contents appear here.
`$SCRATCH` is a throwaway directory outside the repository (the session scratchpad under `/private/tmp`).
`$TEMPLATE` is `~/kuma-template/KUMA-Java/course-demo` (read-only reference).

## 2026-12-02 - Task 0 (read only)

No file in the repository was changed except this log. The template was only read.

| # | Command | Outcome |
|---|---------|---------|
| 1 | `ls -la ~/kuma-template ~/kuma-template/KUMA-Java $TEMPLATE` | Template found. `Stage3-Instruction.pdf` is **not** in `~/kuma-template`. |
| 2 | `git status --short; ls -la; find src/main -name '*.java'; cat pom.xml` | Clean tree on `main` at `dc5fe06`; 117 main classes; pom uses Gson 2.10.1 and shade 3.5.3 with Main-Class `presentation.GameApp`. |
| 3 | `find ~ -maxdepth 3 -iname 'Stage3-Instruction*'; cat READ-ME-FIRST.txt requirement.md` | Assignment found at `~/Downloads/Stage3-Instruction/Stage3-Instruction.pdf`. README and calculator profile read. |
| 4 | Read `KUMA-Guide.pdf` with the PDF reader | Failed: `pdftoppm` is not installed. |
| 5 | Read `~/Downloads/Stage3-Instruction/Stage3-Instruction.pdf` | Read, 4 pages (deadline Dec 15 2026; "Codex is mandatory"). |
| 6 | `which pdftotext python3 java docker; python3 --version; java -version` | No `pdftotext`; Python 3.12.6, Java 23.0.1 (local JDK), Docker present. |
| 7 | `python3 -m venv $SCRATCH/kuma-venv && $SCRATCH/kuma-venv/bin/pip install 'kuma-defuzex[otlp]==0.3.10' pypdf` | Installed kuma-defuzex 0.3.10 and pypdf in the throwaway venv (outside the repo). |
| 8 | `$SCRATCH/kuma-venv/bin/python -I -c '<pypdf extract>' KUMA-Guide.pdf $SCRATCH/kuma-guide.txt` | 15 pages extracted to the scratch directory and read. |
| 9 | `cat evaluate.py java_session.py preflight.py Dockerfile .dockerignore check_kuma.py local_model.py` | Read. `java_session.py` strips `KUMA_*`, `DEFUZEX_*`, `OTEL_*` from the Java environment and waits 120 s per input. |
| 10 | `cat java-example/README.md java-example/pom.xml java-example/src/main/java/*.java` | Read EvalMain, DemoCalculator, EvalTrace, ModelMessageBridge. |
| 11 | `cat`/`sed`/`grep` over `$SCRATCH/kuma-venv/.../kuma/otlp.py` and `kuma/evidence/{otlp_mapping,trace_mapping,trace_semantics,trace_model_content,trace_tool_content,trace}.py`, `kuma/repository/privacy.py` | Read the receiver, the attribute allowlist, model/tool content rules and topology closure. |
| 12 | `cat -n` / `sed -n` / `grep` over `src/main/java/presentation/{GameApp,CliOptions,EnvConfig,CliGameView,GameController}.java`, `src/main/java/llm/*.java`, `src/main/java/agent/LlmTask.java`, `src/main/java/engine/core/RulesEngine.java`, `src/main/java/engine/commands/*.java` | Read the entry point, routing, session state, LLM client and engine. |
| 13 | `ls src/test/java/*/; grep -rn "System.out\|System.err" src/main/java` | Test layout listed; only `GameApp.main` and `GameEventBus` (stderr) touch the standard streams. |
| 14 | `cat .gitignore`; `.env.example` printed with every value masked by `sed 's/=.*/=<value hidden>/'`; `unzip -p target/ai-game-master.jar META-INF/MANIFEST.MF` | `.env` is git-ignored; variable names only; current jar Main-Class is `presentation.GameApp`. The real `.env` was not opened. |
| 15 | `cp $TEMPLATE/java-example/pom.xml $SCRATCH/deptree/ && ./mvnw -f ... dependency:tree` (run in `$SCRATCH`) | Template graph: `opentelemetry-exporter-sender-okhttp:1.68.0` -> `okhttp-jvm:5.5.1` -> `okio-jvm:3.18.1`. |
| 16 | Minimal scratch pom (Gson + `opentelemetry-sdk` + `opentelemetry-exporter-otlp` 1.68.0) `dependency:tree` in `$SCRATCH/deptree2` | Same sender, plus `kotlin-stdlib:2.1.21` at runtime. Only POMs downloaded into `~/.m2`. |
| 17 | `grep` for `getLlmDescription`, `SaveManager` directory creation, `MemoryManager` summarizing; `git rev-parse --short HEAD` | `getLlmDescription` used only by the Swing view; saves create `saves/` under the working directory; HEAD `dc5fe06`. |

## 2026-12-02 - Task 1 (implementation, approved design)

Files were changed as approved; nothing was committed. `$HARNESS` is `$SCRATCH/harness` (outside the repository).

| # | Command | Outcome |
|---|---------|---------|
| 18 | `grep`/`sed` over `World.java`, `GameState.java`, `MemoryManager.java`, `RulesEngine.java` callers; `docker info --format '{{.ServerVersion}}'` | Start location is the Village Square; `executeAll` is called from `GameController` only (twice); Docker 29.5.2 running. |
| 19 | `./mvnw -q -B compile` | Failed: the new pom comment contained `--` (not allowed in XML comments). |
| 20 | `./mvnw -q -B compile` (after rewording the comment) | Compiled. |
| 21 | `./mvnw -q -B test` | 1191 tests, 0 failures, 0 errors, 2 skipped (the existing `LiveProviderSmokeTest`, gated on `LLM_LIVE_TEST`). 54 new tests. |
| 22 | `./mvnw -q -B package`; `unzip -p target/ai-game-master.jar META-INF/MANIFEST.MF`; `unzip -l ... \| grep META-INF/services`; `unzip -p` each services file | Jar 5.2 MB; Main-Class `presentation.GameApp`; `META-INF/services/io.opentelemetry.sdk.common.export.HttpSenderProvider` = `OkHttpHttpSenderProvider` (ServicesResourceTransformer works); `okhttp3/OkHttpClient.class` present. |
| 23 | `$SCRATCH/kuma-venv/bin/python -I $HARNESS/kuma_local_check.py ...` with `java -jar target/ai-game-master.jar --eval-session`, `LLM_PROVIDER=offline` | First two attempts failed on harness setup (`storage_path` must be outside `repo_path`; local runs need `allow_local=True`, KUMA's development-test switch). Third run: 8 inputs through KUMA's real `OtlpTraceReceiver`, every `telemetry_export_ok=True`, trace reasons `[]`, tool arguments/result `present/present`, rejected `flee` recorded with `success:false`, exit 0. |
| 24 | `javac -cp target/ai-game-master.jar -d $HARNESS/java $HARNESS/java/ScriptedEval.java`; harness with `java -cp ...:$HARNESS/java ScriptedEval` | Scripted model (no key, no network): `chat` spans with model input/output `present/present`, tool spans present, reasons `[]`, `model_ok True`, `tool_ok True`. |
| 25 | `java -jar target/ai-game-master.jar --eval-session` with three JSON lines on stdin, `LLM_PROVIDER=offline`, stderr discarded | Captured the starting state text (map, inventory, help) for `kuma/requirement.md`. |
| 26 | `cp $TEMPLATE/{Dockerfile,.dockerignore,evaluate.py,java_session.py,preflight.py,local_model.py,check_kuma.py} kuma/`; `cmp` each against the template | All seven copies byte-identical. Template not modified. |
| 27 | `cp target/ai-game-master.jar kuma/my-agent.jar && docker build -q -t java-agent-eval:course kuma/` | Image built. |
| 28 | `docker run --rm -e PREFLIGHT_INPUTS -e LLM_PROVIDER --mount ...results... java-agent-eval:course python preflight.py` (offline, 8 inputs) | `Preflight: execution PASS; 8 Inputs in one Java session`; spans/models/tools `2 0 1` per step (`1 0 0` for `quit`); reasons `[]`; no "did not confirm Trace export" note. Model notes expected offline. |
| 29 | Same preflight without `LLM_PROVIDER` and without a key | Java printed "Evaluation: no API key for deepseek. Set DEEPSEEK_API_KEY ..." on stderr and exited 1; the runner stopped with an error (docker exit 1), as intended. |
| 30 | `./mvnw -q -B package` (after the `.env` and pom tidy-ups), `shasum -a 256` of both jars, `docker build`, offline preflight again | 1191 tests, 0 failures; `kuma/my-agent.jar` = `target/ai-game-master.jar` (sha256 `35f7699a...`); preflight PASS, 8 inputs. |
| 31 | `git status --short --untracked-files=all`; `git check-ignore -v kuma/my-agent.jar kuma/results/.kuma` | Jar and results are ignored; nothing staged or committed. |

## 2026-12-02 - Task 2b (offline needs the flag; real-model preflight)

| # | Command | Outcome |
|---|---------|---------|
| 32 | `git diff --numstat` and `git diff -U0 ... \| grep '^-'` on `CliOptionsTest.java`, `GameAppCliTest.java` | +20/-0 and +48/-0 against HEAD; no removed or changed existing line (only additions). |
| 33 | `./mvnw -q -B package`; `cp target/ai-game-master.jar kuma/my-agent.jar`; `shasum -a 256` both | 1194 tests, 0 failures, 0 errors, 2 skipped (existing live tests). Jars identical (sha256 `abda27531bbffe28...`). |
| 34 | `docker build -q -t java-agent-eval:course kuma/` | Image rebuilt with the new jar. |
| 35 | `sh -c 'test -n "$DEEPSEEK_API_KEY"'`; `echo "LLM_PROVIDER=$LLM_PROVIDER"`; check `EVAL_ALLOW_OFFLINE`/`PREFLIGHT_MOCK_MODEL` unset | Key set (value not printed); provider `deepseek`; no offline or mock variable. |
| 36 | `docker run --rm -e PREFLIGHT_INPUTS -e DEEPSEEK_API_KEY -e LLM_PROVIDER --mount ...results... java-agent-eval:course python preflight.py` (six project inputs, real DeepSeek model `deepseek-flash`) | `Preflight: execution PASS; 6 Inputs in one Java session`, docker exit 0, 10 s wall. Run `run_15d42108a0fd4a3f8840b827169efe57`. Trace reasons `[]` on every step. |
| 37 | `$SCRATCH/kuma-venv/bin/python -I $HARNESS/analyze_steps.py results/.kuma/runs/run_15d42108... '<inputs>'` | Per step: outputs, root-span times 0.84-2.18 s, no budget or fallback notice; traces `complete`; 10 model spans (all input/output present), 6 tool spans (all arguments/result present). |
| 38 | Python scan of `results/` and the console log for the key (read from the environment, only a count printed) | 0 files contain the key; `sensitive_detected` false on all six steps. |

## 2026-12-04 - Task 3 (deterministic tests, JaCoCo)

Nothing was committed. Scratch programs lived in `$SCRATCH/dump` (outside the repository) and used only `target/classes`.

| # | Command | Outcome |
|---|---------|---------|
| 39 | `find src -name '*.java'`; `grep 'void '` over the existing test classes; `cat pom.xml`, this log | 121 main source files and 109 test files listed; existing tests mapped per class. |
| 40 | Added `jacoco-maven-plugin` 0.8.13 (prepare-agent, report at verify; no thresholds) to `pom.xml` | Already in `~/.m2`; supports Java 23. |
| 41 | `env -u LLM_LIVE_TEST ./mvnw -B verify` (before any new test) | 1194 tests, 0 failures, 0 errors, 2 skipped. Baseline: engine 1791/1823 lines (98.2 %), 766/835 branches (91.7 %); project 6052/6335 (95.5 %), 2810/3244 (86.6 %). |
| 42 | `python3` over `target/site/jacoco/jacoco.csv` and `jacoco.xml` (missed lines with their source) | Uncovered lines listed per deterministic class, then sorted into real gaps and unreachable guards. |
| 43 | `java -cp target/classes:<gson> $SCRATCH/dump/Dump.java` | A sample save printed to `$SCRATCH` to find the real field names. |
| 44 | `./mvnw -q -B test -Djacoco.skip=true -Dtest=...` for each new test class | `CommandArgumentsTest` 17, `NestedWeightLimitTest` 4 passed. `DamagedSaveTest` failed once: a save without an item weight was refused with a Java NPE text as the reason. |
| 45 | `java ... $SCRATCH/dump/Msgs.java` (20 damaged saves, reasons printed) | All refused and the game unchanged; Java internals in the reason for `weight`, `equipped` and enum fields. |
| 46 | Edited `StateJson.java` (`decimal` and `constant` helpers, `integer` for `equipped`); same scratch run | Reasons now "missing weight", "unknown class BARD", and so on. `DamagedSaveTest` 41 passed, other save tests still pass. |
| 47 | `./mvnw -q -B dependency:build-classpath`; `java ... $SCRATCH/dump/Eval.java` | Checked a scripted eval session; the unlock turn does contain the Tool Shed text (an earlier failure was my assertion, not the game). |
| 48 | `./mvnw -q -B test -Djacoco.skip=true -Dtest=EvalScriptedModelSessionTest,EvalMainTest,EnvConfigTest,DialogueCommandsTest,SaveManagerReadFailureTest` | All passed. |
| 49 | `env -u LLM_LIVE_TEST ./mvnw -B verify` | 1268 tests, 0 failures, 0 errors, 2 skipped (live tests). Engine 1808/1824 lines (99.1 %), 808/843 branches (95.8 %); project 6074/6340 (95.8 %), 2857/3252 (87.9 %). |
