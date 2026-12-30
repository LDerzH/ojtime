#!/usr/bin/env bash
set -euo pipefail
root=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
rev=$(git -C "$root" rev-parse HEAD)
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
git -C "$root" archive "$rev" | tar -x -C "$scratch"
"$scratch/scripts/build.sh" "$@"
"$scratch/scripts/test-postgres.sh"
python3 "$scratch/tests/test_release_announcement.py"
python3 "$scratch/tests/frontend_loading.py"
python3 "$scratch/tests/mobile_classroom.py"
python3 "$scratch/tests/community_pagination.py"
python3 "$scratch/tests/attendance_seat_chart.py"
python3 "$scratch/tests/leader_nav.py"
python3 "$scratch/tests/ranking.py"
python3 "$scratch/tests/admin_navigation.py"
out="$root/release/$rev"
mkdir -p "$root/release"
stage=$(mktemp -d "$root/release/.bundle.XXXXXX")
cp "$scratch/ojtime-web/target/ojtime-web-0.1.0.jar" "$stage/backend.jar"
cp -r "$scratch/ojtime-frontend/dist" "$stage/frontend"
echo "$rev" >"$stage/REVISION"
(cd "$stage"; find REVISION backend.jar frontend -type f -print0 | sort -z | xargs -0 sha256sum >SHA256SUMS)
mv -T "$stage" "$out"
echo "$out"
