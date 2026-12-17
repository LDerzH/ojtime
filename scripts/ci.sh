#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"

if [[ -n "$(git status --porcelain)" ]]; then
  echo "ci: working tree is not clean; commit first" >&2
  git status --short >&2
  exit 1
fi

if [[ -d /vol1/@appdata/ojtime/toolchain ]]; then
  export MAVEN_REPO="${MAVEN_REPO:-/vol1/@appdata/ojtime/toolchain/.m2/repository}"
  export NODE_BIN="${NODE_BIN:-/vol1/@appcenter/nodejs_v24/bin/node}"
  export OJTIME_NODE_MODULES="${OJTIME_NODE_MODULES:-/vol1/@appdata/ojtime/toolchain/local/node_modules}"
  export PYTHONPATH="${PYTHONPATH:-/vol1/@appdata/ojtime/toolchain/local/python}"
  export CHROMIUM_PATH="${CHROMIUM_PATH:-/usr/bin/chromium}"
  export PG_BIN="${PG_BIN:-/usr/lib/postgresql/15/bin}"
fi

exec "$root/scripts/package.sh" -o "$@"
