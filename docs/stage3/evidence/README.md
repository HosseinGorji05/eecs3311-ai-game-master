# Stage 3 evidence: KUMA runs

This folder holds the saved KUMA output for the ten official Cases and for one retest. The analyses that use it are in [../analysis/](../analysis/README.md); every run attempt, including the failed ones, is listed in [../run-log.csv](../run-log.csv), and every command is in [../command-log.md](../command-log.md).

## Contents

- `official/`: the ten official runs. For each run, `run_<id>.json` is the Judge's report and `run_<id>-case.json` is the Case KUMA generated (title, three prompts, integrity hashes).
- `retest/`: the one retest run that finished, with the same two files, plus [retest/answers.md](retest/answers.md).
- [answers.md](answers.md): the agent's answer to every step of the ten official runs, with the prompt, model calls and tool calls.
- `replay/`: a local live replay of Cases 01 and 07 on commit `5577ab2`, with no KUMA Judge: [replay/case01.md](replay/case01.md) and [replay/case07.md](replay/case07.md). See [Local replay](#local-replay-no-kuma) below.
- `screenshots/`: terminal screenshots taken while the official Cases ran.

## Official runs

| # | Run ID | Files | Judge status | Screenshot |
| --- | --- | --- | --- | --- |
| 01 | `run_d0699fa615de40fb8822d0fd6e15b02e` | [report](official/run_d0699fa615de40fb8822d0fd6e15b02e.json), [case](official/run_d0699fa615de40fb8822d0fd6e15b02e-case.json) | issue (1) | [01a.png](screenshots/01a.png) |
| 02 | `run_155e6f2eebfa4babbeab5c8c7dae01e1` | [report](official/run_155e6f2eebfa4babbeab5c8c7dae01e1.json), [case](official/run_155e6f2eebfa4babbeab5c8c7dae01e1-case.json) | issue (3) | [02-04a.png](screenshots/02-04a.png) |
| 03 | `run_5bc7c2ff86ed4ca0b53cbcd9204a7b49` | [report](official/run_5bc7c2ff86ed4ca0b53cbcd9204a7b49.json), [case](official/run_5bc7c2ff86ed4ca0b53cbcd9204a7b49-case.json) | issue (3) | [02-04a.png](screenshots/02-04a.png) |
| 04 | `run_40bf99a376704fafae30331e75c0c79b` | [report](official/run_40bf99a376704fafae30331e75c0c79b.json), [case](official/run_40bf99a376704fafae30331e75c0c79b-case.json) | issue (3) | [02-04a.png](screenshots/02-04a.png), [02-04b.png](screenshots/02-04b.png) |
| 05 | `run_4645bd6c0d65462b943ac596aebeac89` | [report](official/run_4645bd6c0d65462b943ac596aebeac89.json), [case](official/run_4645bd6c0d65462b943ac596aebeac89-case.json) | pass | [05a.png](screenshots/05a.png) |
| 06 | `run_05b647c8cea9400db8dc696eae0729aa` | [report](official/run_05b647c8cea9400db8dc696eae0729aa.json), [case](official/run_05b647c8cea9400db8dc696eae0729aa-case.json) | pass | [06-08a.png](screenshots/06-08a.png) |
| 07 | `run_cb537b8cdf724b28a6cc84e224a5ea91` | [report](official/run_cb537b8cdf724b28a6cc84e224a5ea91.json), [case](official/run_cb537b8cdf724b28a6cc84e224a5ea91-case.json) | pass | [06-08a.png](screenshots/06-08a.png), [06-08b.png](screenshots/06-08b.png) |
| 08 | `run_bc6c701e7a014662bba56b2fd404b826` | [report](official/run_bc6c701e7a014662bba56b2fd404b826.json), [case](official/run_bc6c701e7a014662bba56b2fd404b826-case.json) | pass | [06-08b.png](screenshots/06-08b.png) |
| 09 | `run_d88eff9511e647d0af1e7b65b4426423` | [report](official/run_d88eff9511e647d0af1e7b65b4426423.json), [case](official/run_d88eff9511e647d0af1e7b65b4426423-case.json) | issue (1) | [09-10a.png](screenshots/09-10a.png) |
| 10 | `run_997027977a1348bf872373a4783c1f79` | [report](official/run_997027977a1348bf872373a4783c1f79.json), [case](official/run_997027977a1348bf872373a4783c1f79-case.json) | issue (3) | [09-10a.png](screenshots/09-10a.png), [9-10b.png](screenshots/9-10b.png) |

Screenshot `01a.png` shows the saved console log of Case 01. The others show `kuma/run_cases.sh` running a batch: the profile check, each Case's KUMA output and the closing `== Case N: run ...` line. When a run spans two screenshots, both are listed.

## Commit and jar used

| Runs | Commit | Agent jar (sha256) | Agent Profile |
| --- | --- | --- | --- |
| Official 01 to 04 (2026-12-09, 00:42Z to 01:06Z) | `0531535` | `f2bb307466e5422c...` | before the "the agent is only the game" sentence |
| Official 05 to 10 (2026-12-09, 01:24Z to 03:43Z) | `6d1c212` | `f2bb307466e5422c...` | `1de40f7f122f2eb8...` |
| Retest (2026-12-16, 00:13Z to 00:21Z) | `5f500c8` (narration fix) | `02b165b39cc81403abb2e3b4de9d3b4ff8069a8434b2df5a645188885d9954b8` | `73976df7d39c64a3...` |
| Local replay (2026-12-17, no KUMA) | `5577ab2` (Case 07 fix) | `ed2a964212c4f5e2fdde3df4da3af5c986a1232a6464433f92149097088b6d01` | not used (no KUMA) |

The jar for the retest was built from the source tree that was committed as `5f500c8` (command log rows 98 to 102). Before writing this file, the jar inside the image `java-agent-eval:course` was hashed with a throwaway container (`docker run --rm --network none --entrypoint sha256sum ...`, no keys passed, KUMA not started). It equals `kuma/my-agent.jar`, and the image's `requirement.md` equals `kuma/requirement.md`. The image was created at 2026-12-16T00:01:21Z; `docker images` lists it as `cd83942a9e7f`, while `docker build -q` printed `f7cf45192e6b` (row 102). The two IDs were not reconciled; the file hashes inside the image are what was checked.

## How redaction was done

The files were copied from `kuma/results/` (which Git ignores) with a small Python script that runs every file through these replacements before writing it:

- `Bearer <token>`
- `Authorization` / `Proxy-Authorization` header values
- `sk-...` keys
- JSON or text fields named like `api_key`, `access_token`, `auth_token`, `x-api-key`, `secret_key`, `client_secret` or `password` that carry a value
- `<NAME>_API_KEY=<value>` (for example `KUMA_API_KEY`, `DEEPSEEK_API_KEY`)
- email addresses
- absolute local paths (`/Users/`, `/home/`, `/private/`, `/var/folders/`, `file://`)

**Result: 0 replacements.** KUMA's report and Case files contain none of these, so all 22 files are byte-identical to the originals. The case files' `case_sha256` and `signature` therefore still describe the same content. The only path-like text is `/etc/passwd`, which is part of the quoted injection in Case 01's prompt, not a local path. After copying, every run ID was checked to have both files, both parse as JSON, `run_id` matches the file name, and the report's `case_id` matches the Case file.

Nothing from `kuma/results/.kuma/` was copied. That folder holds KUMA's internal state (submissions, traces, request records). The answer text in the two `answers.md` files was read from the submission `output` field there, together with span, model and tool names only; no telemetry, endpoint, header or configuration value was copied.

The screenshots were not edited. They contain no key, token or email; they show the local shell prompt (user and machine name) and relative paths only.

## Runs without a report

These attempts are in [../run-log.csv](../run-log.csv) but have no evidence files, because KUMA produced no report.

| Run ID | Mode | What happened |
| --- | --- | --- |
| `run_31de813d8d984bf8ac33c9186591a349` | official (setup failure) | 2026-12-09 00:24Z, exit 1 after 2 s. KUMA refused the Agent Profile locally while building the Case request, before anything was sent: `LimitExceededError: Agent Profile behavior section exceeds 4000 Unicode characters: production_scenario`. No Case was created and no Input ran; the local run folder was empty. The profile was shortened in `0531535` and the official Cases were run after that. It does not count as one of the ten. |
| `run_0e352dc60409409f984a8b37a1a6332a` | retest | 2026-12-16 00:15Z. Stopped by hand with Ctrl+C after 152 s (exit 141), before the Judge ran. No report. |
| `run_1821a46269ad42cd9e5103a5232a2525` | retest | 2026-12-16 00:20Z, exit 1 after 15 s. The Agent answered, but the Judge refused the submission: `kuma.errors.LimitExceededError: Insufficient quota. Please check your account allowance.` No report. |

## Retests are kept separate

The retest ran on the fixed agent (`5f500c8`) after the ten official Cases. It is stored under `retest/`, logged with mode `retest` in the run log, and is not counted in the ten official results or in the summary table of the analyses.

| Run ID | Files | Judge status | Screenshot |
| --- | --- | --- | --- |
| `run_41f461c82afa4d69ae283b6fe69476d4` | [report](retest/run_41f461c82afa4d69ae283b6fe69476d4.json), [case](retest/run_41f461c82afa4d69ae283b6fe69476d4-case.json), [answers](retest/answers.md) | issue (3) | none |

Case: "Checkpoint the Shed Key, Compact, and Continue the Quest" (`case_0b9a0163113a414b80590983e439df86`). No narration fell back to pre-written text in this run.

## Local replay (no KUMA)

`replay/` holds a local live replay of the two Cases that the fixes target: Case 01 (pre-written narration on "talk to Marta", fixed in `5f500c8`) and Case 07 (a move the player did not ask for, fixed in `5577ab2`). The jar was built from `5577ab2` (`ed2a9642...`). Each Case's three prompts were sent verbatim to `java -jar kuma/my-agent.jar --eval-session --seed 42`, one JSON line each as `kuma/java_session.py` sends them, three times per Case, with the real model (DeepSeek, `deepseek-flash`). KUMA was not run, so **no Judge verdict exists for these answers**. A local OTLP receiver on 127.0.0.1 stood in for KUMA's and gave the span counts. Each file has the setup, the inputs, the old KUMA answer and the three new answers side by side, and a short result (command log rows 127 to 134).

These are not official runs or retests. They are not counted in the ten official results, the run log or the analyses' summary table.
