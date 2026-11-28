#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
baseline="$("$root/run.sh" baseline@v1)"
repeat="$("$root/run.sh" baseline@v1)"
[[ "$baseline" == "$repeat" ]]
expected='{"members":[{"id":101,"name":"Fixture Member"}],"activity":[{"id":201,"member_id":101,"occurred_at":"2025-01-01T09:00:00+00:00"}]}'
[[ "$baseline" == "$expected" ]]
printf 'PASS baseline@v1 matches the expected state in two fresh databases\n'

empty="$("$root/run.sh" empty-activity@v1)"
expected='{"members":[{"id":101,"name":"Fixture Member"}],"activity":[]}'
[[ "$empty" == "$expected" ]]
printf 'PASS empty-activity@v1 has a member and no activity\n'

busy="$("$root/run.sh" busy-activity@v1)"
expected='{"members":[{"id":101,"name":"Fixture Member"}],"activity":[{"id":201,"member_id":101,"occurred_at":"2025-01-01T09:00:00+00:00"},{"id":202,"member_id":101,"occurred_at":"2025-01-01T09:05:00+00:00"},{"id":203,"member_id":101,"occurred_at":"2025-01-01T09:10:00+00:00"},{"id":204,"member_id":101,"occurred_at":"2025-01-01T09:15:00+00:00"}]}'
[[ "$busy" == "$expected" ]]
printf 'PASS busy-activity@v1 has four distinct activities in ID order\n'

scratch="$(mktemp -d)"
trap 'rm -rf -- "$scratch"' EXIT
cp -R "$root/run.sh" "$root/v1" "$scratch/"
printf '\nSELECT missing_column FROM fixture_member;\n' >> "$scratch/v1/baseline.sql"
if "$scratch/run.sh" baseline@v1 > "$scratch/stdout" 2> "$scratch/stderr"; then
    printf 'Expected the invalid SQL to fail\n' >&2
    exit 1
fi
[[ ! -s "$scratch/stdout" ]]
grep -q 'column "missing_column" does not exist' "$scratch/stderr"
printf 'PASS invalid SQL fails without emitting a snapshot\n'
