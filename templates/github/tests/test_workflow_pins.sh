#!/usr/bin/env bash
# 공급망 시험: bash templates/github/tests/test_workflow_pins.sh
# 우리가 나눠 주는 Action 템플릿(PR 요약, 아키텍처 검사)과 저장소 워크플로(CodeQL)가
#  - uses: 를 모두 40자리 커밋 SHA로 고정하고 뒤에 '# v<버전>' 주석을 달았는지
#  - permissions: 를 적었고 write-all·불필요한 쓰기 권한이 없는지
#  - pull_request_target 을 쓰지 않는지
#  - (네트워크가 되면) 주석의 버전 태그가 그 SHA를 가리키는지(TEAMAI_OFFLINE=1이면 건너뜀)
# 그리고 키트의 .gitignore가 .teamai/key·.teamai/local.json을 빼는지 본다.
set -u
repo="$(cd "$(dirname "$0")/../../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
fail=0
check() { if [ "$2" = "1" ]; then echo "ok   $1"; else echo "FAIL $1"; fail=1; fi; }

# 아키텍처 검사 워크플로는 arch_check.py가 만드는 내용을 그대로 본다.
python3 -c 'import sys; sys.path.insert(0, sys.argv[1]); import arch_check; print(arch_check.WORKFLOW)' \
  "$repo/.teamai/hooks" > "$tmp/teamai-arch-check.yml"

files=("$repo"/templates/github/*.yml "$repo"/.github/workflows/*.yml "$tmp/teamai-arch-check.yml")
for f in "${files[@]}"; do
  name="${f#"$repo"/}"
  [ "$f" = "$tmp/teamai-arch-check.yml" ] && name="arch_check.WORKFLOW"
  bad_uses="$(grep -nE '^\s*-?\s*uses:' "$f" | grep -vE 'uses:\s*[A-Za-z0-9_.-]+/[A-Za-z0-9_./-]+@[0-9a-f]{40}\s+#\s*v[0-9]+(\.[0-9]+)*\s*$' || true)"
  check "$name: uses: 가 모두 SHA 고정 + 버전 주석" "$([ -z "$bad_uses" ] && echo 1)"
  [ -n "$bad_uses" ] && echo "     $bad_uses"
  check "$name: permissions: 있음" "$(grep -qE '^permissions:' "$f" && echo 1)"
  check "$name: write-all 없음" "$(! grep -qE 'permissions:\s*write-all' "$f" && echo 1)"
  check "$name: pull_request_target 없음" "$(! grep -q 'pull_request_target' "$f" && echo 1)"
  # 허용하는 쓰기 권한: PR 요약 코멘트(pull-requests), CodeQL 결과 올리기(security-events)만.
  extra_write="$(grep -E '^\s+[a-z-]+:\s*write\s*$' "$f" | grep -vE '^\s+(pull-requests|security-events):' || true)"
  check "$name: 필요 없는 쓰기 권한 없음" "$([ -z "$extra_write" ] && echo 1)"
done

# 주석의 버전 태그가 그 SHA인지 확인한다(태그가 바뀌었거나 오타면 실패).
if [ "${TEAMAI_OFFLINE:-}" = "1" ]; then
  echo "skip SHA ↔ 태그 확인(TEAMAI_OFFLINE=1)"
else
  grep -hoE '[A-Za-z0-9_.-]+/[A-Za-z0-9_./-]+@[0-9a-f]{40}\s+#\s*v[0-9.]+' "${files[@]}" | sort -u > "$tmp/pins"
  while read -r ref _ tag; do
    action="${ref%@*}"; sha="${ref#*@}"
    owner_repo="$(printf '%s' "$action" | cut -d/ -f1-2)"
    got="$(git ls-remote --tags "https://github.com/$owner_repo" "refs/tags/$tag" "refs/tags/$tag^{}" 2>/dev/null | awk '{print $1}')"
    if [ -z "$got" ]; then
      echo "skip $action $tag: 태그를 읽지 못함(네트워크?)"
      continue
    fi
    check "$action $tag → $sha" "$(printf '%s\n' "$got" | grep -qx "$sha" && echo 1)"
  done < "$tmp/pins"
fi

# 키트 .gitignore: install-kit.sh로 빈 저장소에 넣어 보고 키·로컬 설정이 빠지는지 본다.
dest="$tmp/team-repo"
mkdir -p "$dest" && git -C "$dest" init -q -b main
bash "$repo/scripts/install-kit.sh" "$dest" > /dev/null 2>&1
check "키트 .gitignore에 .teamai/key" "$(grep -qxF '.teamai/key' "$dest/.gitignore" && echo 1)"
check "키트 .gitignore에 .teamai/local.json" "$(grep -qxF '.teamai/local.json' "$dest/.gitignore" && echo 1)"
mkdir -p "$dest/.teamai"
printf 'tai_m_x\n' > "$dest/.teamai/key"
printf '{}' > "$dest/.teamai/local.json"
check "git이 .teamai/key·local.json을 무시" "$(git -C "$dest" check-ignore -q .teamai/key && git -C "$dest" check-ignore -q .teamai/local.json && echo 1)"

exit $fail
