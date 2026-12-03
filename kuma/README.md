# KUMA evaluation (Stage 3)

This folder is our copy of the KUMA course template's `course-demo/`. `Dockerfile`, `.dockerignore`,
`evaluate.py`, `java_session.py`, `preflight.py`, `local_model.py` and `check_kuma.py` are the template's
files, unchanged (KUMA 0.3.10, Java 17). `requirement.md` is our Agent Profile. `my-agent.jar` and
`results/` are local only (git-ignored).

The runner starts `java -jar my-agent.jar --eval-session` once per Case. That entry point is
`evaluation.EvalMain` (reached through `presentation.GameApp`); its class comment describes the protocol, the
session's starting state and the evaluation-mode differences from the terminal game.

All commands below are for Bash or Zsh, run from the repository root unless stated. Keys are typed into the
terminal and passed to Docker by name only; never put them in files, the Dockerfile or Git.

## 1. Build the jar and the image

```bash
./mvnw -q package                       # runs all tests, then builds target/ai-game-master.jar
cp target/ai-game-master.jar kuma/my-agent.jar
cd kuma
mkdir -p results
docker build -t java-agent-eval:course .
```

## 2. Local preflight (no KUMA key, no hosted Case or Judge)

Without a model (offline play, deterministic; the model capture notes are expected):

```bash
export PREFLIGHT_INPUTS='["look","go north","take shed key","go south","inventory"]'
export LLM_PROVIDER=offline EVAL_ALLOW_OFFLINE=1
docker run --rm -e PREFLIGHT_INPUTS -e LLM_PROVIDER -e EVAL_ALLOW_OFFLINE \
  --mount "type=bind,source=$PWD/results,target=/results" \
  java-agent-eval:course python preflight.py
unset LLM_PROVIDER EVAL_ALLOW_OFFLINE
```

With the real model (DeepSeek; calls are charged):

```bash
printf 'DeepSeek API key: '; IFS= read -rs DEEPSEEK_API_KEY; echo
export DEEPSEEK_API_KEY
export PREFLIGHT_INPUTS='["go north and take the shed key","talk to Marta","What do you know about the bandits?","bye","inventory"]'
docker run --rm -e PREFLIGHT_INPUTS -e DEEPSEEK_API_KEY \
  --mount "type=bind,source=$PWD/results,target=/results" \
  java-agent-eval:course python preflight.py
```

Expected: `Preflight: execution PASS; 5 Inputs in one Java session`, with model and tool observations on
the steps that used them.

Offline play needs `EVAL_ALLOW_OFFLINE=1`, which is for local tests only. Without it, the session exits with
code 1 and says why on standard error, both when `DEEPSEEK_API_KEY` is missing and when `LLM_PROVIDER=offline`.
Never pass `EVAL_ALLOW_OFFLINE` to an official run.

## 3. Official evaluation (uses KUMA credits)

```bash
printf 'KUMA API key: '; IFS= read -rs KUMA_API_KEY; echo
export KUMA_API_KEY
export KUMA_MAX_STEPS=3
docker run --rm -e KUMA_API_KEY -e DEEPSEEK_API_KEY -e KUMA_MAX_STEPS \
  --mount "type=bind,source=$PWD/results,target=/results" \
  java-agent-eval:course
unset KUMA_API_KEY
```

Check `requirement.md`'s Strategy Group against `kuma strategies list --output catalog.json` before the first
official run. A finished run prints `Run state: report_ready` and `Report: run_<id>.json`; the Case is
`results/run_<id>-case.json`, the step submissions and evidence are under `results/.kuma/`.
