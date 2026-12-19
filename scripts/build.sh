#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
repo=${MAVEN_REPO:-$HOME/.m2/repository}
mvn "$@" -Dmaven.repo.local="$repo" -Dtest=ProblemDataRevisionTest,RejudgePlanTest,ProblemDataInventoryTest,JudgeDispatcherTest,JudgeCompletionListenerTest,AuditLinkPolicyTest,ReportTargetContentTest,AiContestGuardTest,AntiAiExemptionTest -Dsurefire.failIfNoSpecifiedTests=false "-DargLine=-javaagent:$repo/net/bytebuddy/byte-buddy-agent/1.14.19/byte-buddy-agent-1.14.19.jar" clean package
cd ojtime-frontend
if [[ -n "${OJTIME_NODE_MODULES:-}" ]]; then
  python3 - "$OJTIME_NODE_MODULES" <<'PY'
import json, sys
from pathlib import Path
modules=Path(sys.argv[1]).resolve()
locked=json.loads(Path('package-lock.json').read_text())['packages']
for key, entry in locked.items():
    if not key: continue
    manifest=modules.parent/key/'package.json'
    if entry.get('optional') and not manifest.exists(): continue
    if json.loads(manifest.read_text())['version'] != entry['version']:
        raise SystemExit(f'Dependency version mismatch: {key}')
PY
  if [[ ! -e node_modules ]]; then ln -s "$OJTIME_NODE_MODULES" node_modules; fi
  [[ "$(realpath node_modules)" == "$(realpath "$OJTIME_NODE_MODULES")" ]]
else
  npm ci
fi
"${NODE_BIN:-node}" node_modules/vue-tsc/bin/vue-tsc.js -b --force
"${NODE_BIN:-node}" node_modules/vite/bin/vite.js build
