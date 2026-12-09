#!/usr/bin/env bash
# Check the Agent Profile against the official Case limits, using KUMA's own code inside the image.
#
#   kuma/check_profile.sh          check the image's /workspace/requirement.md (what a run sends),
#                                  and stop if it differs from kuma/requirement.md (image not rebuilt)
#   kuma/check_profile.sh FILE     check FILE instead (for a draft, before rebuilding the image)
#
# The container runs with --network none, so nothing reaches KUMA. It parses the profile with KUMA's
# parse_agent_profile and applies KUMA's own checks for the three behavior sections and agent_description.
# Exit 0: within the limits. Exit 1: over a limit, invalid, or the image is stale. Exit 2: setup error.

set -u -o pipefail

IMAGE="java-agent-eval:course"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"

if [ $# -gt 1 ]; then echo "usage: kuma/check_profile.sh [FILE]" >&2; exit 2; fi
if [ $# -eq 1 ]; then
  file="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
  target="/check/profile.md"
else
  file="$ROOT/kuma/requirement.md"
  target="/workspace/requirement.md"
fi
[ -f "$file" ] || { echo "check_profile: $file not found" >&2; exit 2; }
docker image inspect "$IMAGE" >/dev/null 2>&1 || { echo "check_profile: image $IMAGE not found" >&2; exit 2; }

docker run --rm -i --network none --entrypoint python \
  --mount "type=bind,source=$file,target=/check/profile.md,readonly" \
  -e TARGET="$target" "$IMAGE" - <<'PY'
import os
import sys
from types import SimpleNamespace

from kuma.errors import KumaError
from kuma.providers import official_case as oc
from kuma.repository.agent_profiles import parse_agent_profile

target = os.environ["TARGET"]
if target != "/check/profile.md":
    with open(target, "rb") as image_copy, open("/check/profile.md", "rb") as local_copy:
        if image_copy.read() != local_copy.read():
            print("Profile check: the image's requirement.md differs from kuma/requirement.md; rebuild the image.")
            sys.exit(1)

try:
    profile = parse_agent_profile(target)
except KumaError as error:
    print("Profile check: FAIL, profile does not parse:", error)
    sys.exit(1)

description = (profile.agent_description or "").strip()
print(f"{'field':<24}{'chars':>7}{'limit':>7}{'bytes':>7}{'limit':>7}")
print(f"{'agent_description':<24}{len(description):>7}{2000:>7}{len(description.encode()):>7}{'-':>7}")
for name in oc._BEHAVIOR_SPEC_FIELDS:
    text = (profile.sections.get(name) or "").strip()
    print(f"{name:<24}{len(text):>7}{oc._MAX_BEHAVIOR_FIELD_CHARS:>7}"
          f"{len(text.encode()):>7}{oc._MAX_BEHAVIOR_FIELD_BYTES:>7}")

# KUMA's own checks, the same functions official Case generation calls before sending anything.
context = SimpleNamespace(agent_description=profile.agent_description,
                          agent_profile_sections=profile.sections)
try:
    oc._agent_description(context)
    oc._behavior_spec(context)
except KumaError as error:
    print("Profile check: FAIL,", error)
    sys.exit(1)
print("Profile check: PASS (", target, ")")
PY
