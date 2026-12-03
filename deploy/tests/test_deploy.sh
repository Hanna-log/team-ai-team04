#!/usr/bin/env bash
# deploy.sh의 동기화, .env 생성, Compose 경로를 임시 폴더와 모의 SSH로 시험한다.
set -euo pipefail
source_repo="$(cd "$(dirname "$0")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
fail=0
check() { if eval "$2"; then echo "ok   $1"; else echo "FAIL $1"; fail=1; fi; }

repo="$tmp/repo"
mkdir -p "$repo"
git -C "$source_repo" ls-files -z -- .dockerignore deploy gradle gradlew settings.gradle server web docs/guide docs/design/screenshots \
  templates/github/teamai-pr-summary.yml templates/github/teamai-review-sync.yml \
  .teamai/VERSION .teamai/setup.sh .teamai/rules.json .teamai/githooks .teamai/hooks \
  .claude/settings.json .codex/hooks.json .agents/hooks.json \
  scripts/install-kit.sh scripts/package-kit.sh scripts/remote-install-kit.sh |
  rsync -a --from0 --files-from=- "$source_repo/" "$repo/"
git -C "$repo" init -q
git -C "$repo" add .
printf 'fixture credential\n' > "$repo/deploy/observability/credentials.txt"
git -C "$repo" add deploy/observability/credentials.txt
for p in .teamai/key .teamai/local.json .teamai/rules-state.json .teamai/summary.log \
  .teamai/git-state/session.json web/.env.local web/src/scratch.tmp server/src/scratch.log deploy/access.log; do
  mkdir -p "$repo/$(dirname "$p")"
  printf 'local fixture\n' > "$repo/$p"
done
dist="$repo/ide/intellij/build/distributions"
mkdir -p "$dist"
printf 'extension fixture\n' > "$dist/team-ai-intellij-test.zip"
mkdir -p "$repo/build/guide"
printf '# guide fixture\n' > "$repo/build/guide/team-ai-guide.md"
printf '%%PDF-1.4 fixture\n' > "$repo/build/guide/team-ai-guide.pdf"
printf '2026-12-01\n' > "$repo/build/guide/VERSION"

dest="$tmp/remote"
mkdir -p "$dest"
TEAMAI_RSYNC_DEST="$dest" TEAMAI_HOST=203.0.113.10 bash "$repo/deploy/deploy.sh" test-alias > "$tmp/out1" 2>&1

check "compose 파일이 올라감" "[ -f '$dest/deploy/compose.prod.yaml' ]"
check "server 소스가 올라감" "[ -d '$dest/server/src' ]"
check "서버 기동·훈련 스크립트가 올라감" "[ -f '$dest/deploy/start-server.sh' ] && [ -f '$dest/deploy/train-aot.sh' ]"
for p in README.md compose.yaml prometheus.yml loki.yaml teamai.alloy grafana/dashboards/teamai.json \
  grafana/provisioning/dashboards/teamai.yaml grafana/provisioning/datasources/loki.yaml \
  grafana/provisioning/datasources/prometheus.yaml Grafana.Caddyfile https.compose.yaml; do
  check "관측 파일이 올라감: $p" "cmp -s '$repo/deploy/observability/$p' '$dest/deploy/observability/$p'"
done
for p in .git node_modules web/node_modules server/build build .gradle .teamai ide/intellij/build web/dist \
  web/.env.local web/src/scratch.tmp server/src/scratch.log deploy/access.log deploy/observability/credentials.txt; do
  check "제외: $p" "[ ! -e '$dest/$p' ]"
done
check "확장 zip이 downloads에" "[ -f '$dest/deploy/downloads/team-ai-intellij-test.zip' ]"
check "확장 체크섬이 함께 올라가고 맞음" "(cd '$dest/deploy/downloads' && shasum -a 256 -c team-ai-intellij-test.zip.sha256 team-ai-intellij-latest.zip.sha256 > /dev/null)"
check "latest zip 이름과 내용 유지" "cmp -s '$dist/team-ai-intellij-test.zip' '$dest/deploy/downloads/team-ai-intellij-latest.zip'"
check "동기화 중 만든 파일은 빌드 폴더에 남기지 않음" "[ ! -e '$dist/team-ai-intellij-latest.zip' ] && [ ! -e '$dist/team-ai-intellij-test.zip.sha256' ]"
dl="$dest/deploy/downloads"
for f in teamai-kit.tar.gz install-kit.sh team-ai-guide.md team-ai-guide.pdf teamai-pr-summary.yml teamai-review-sync.yml teamai-arch-check.yml; do
  check "자료실 파일과 체크섬: $f" "[ -s '$dl/$f' ] && (cd '$dl' && shasum -a 256 -c '$f.sha256' > /dev/null)"
done
check "원격 install-kit.sh에 TEAMAI_HOST 기본 주소 주입" "grep -q 'DEFAULT_SERVER=\"https://203.0.113.10\"' '$dl/install-kit.sh'"
check "아키텍처 검사 예시는 예시 패키지로 만듦" "grep -q 'com.example.app.architecture' '$dl/teamai-arch-check.yml'"
check "자료실 목록 index.json의 크기·체크섬이 파일과 맞음" "python3 - '$dl' '$repo/.teamai/VERSION' <<'PY'
import hashlib, json, os, sys
d, ver_file = sys.argv[1:3]
kit_ver = open(ver_file, encoding='utf-8').read().strip()
items = json.load(open(os.path.join(d, 'index.json')))['items']
names = [i['file'] for i in items]
assert names[0] == 'teamai-kit.tar.gz', names
assert {'install-kit.sh', 'team-ai-intellij-latest.zip', 'team-ai-intellij-test.zip', 'team-ai-guide.pdf', 'team-ai-guide.md', 'teamai-pr-summary.yml'} <= set(names), names
for i in items:
    p = os.path.join(d, i['file'])
    assert i['size'] == os.path.getsize(p) and i['sha256'] == hashlib.sha256(open(p, 'rb').read()).hexdigest(), i
    assert i['name'] and i['checksumFile'] == i['file'] + '.sha256'
by = {i['file']: i for i in items}
assert by['teamai-kit.tar.gz']['version'] == kit_ver, by['teamai-kit.tar.gz']
assert by['team-ai-intellij-latest.zip']['version'] == 'test' and by['team-ai-guide.pdf']['version'] == '2026-12-01'
PY"
check ".env 생성" "[ -f '$dest/deploy/.env' ]"
check ".env 권한 600" "[ \"\$(stat -f %Lp '$dest/deploy/.env' 2>/dev/null || stat -c %a '$dest/deploy/.env')\" = 600 ]"
check "비밀번호 32자" "grep -Eq '^POSTGRES_PASSWORD=[A-Za-z0-9]{32}$' '$dest/deploy/.env'"
pw="$(grep '^POSTGRES_PASSWORD=' "$dest/deploy/.env" | cut -d= -f2)"
check "비밀번호 화면 미출력" "! grep -q '$pw' '$tmp/out1'"
check "앱 비밀번호 32자, 슈퍼유저와 다름" "grep -Eq '^TEAMAI_APP_DB_PASSWORD=[A-Za-z0-9]{32}$' '$dest/deploy/.env' && ! grep -q '^TEAMAI_APP_DB_PASSWORD=$pw$' '$dest/deploy/.env'"
check "IP면 TEAMAI_TLS=ip" "grep -q '^TEAMAI_TLS=ip$' '$dest/deploy/.env'"
check "TEAMAI_HOST 채움" "grep -q '^TEAMAI_HOST=203.0.113.10$' '$dest/deploy/.env'"
check "새 .env는 AOT를 켬" "grep -qx 'TEAMAI_AOT=on' '$dest/deploy/.env'"

cp "$dest/deploy/.env" "$tmp/env.before"
TEAMAI_RSYNC_DEST="$dest" TEAMAI_HOST=other.example.xyz bash "$repo/deploy/deploy.sh" test-alias > "$tmp/out2" 2>&1
check "다시 돌려도 .env 그대로" "cmp -s '$tmp/env.before' '$dest/deploy/.env'"

rm "$dest/deploy/.env"
TEAMAI_RSYNC_DEST="$dest" TEAMAI_HOST=team.example.xyz bash "$repo/deploy/deploy.sh" test-alias > "$tmp/out3" 2>&1
check "도메인이면 TEAMAI_TLS=auto" "grep -q '^TEAMAI_TLS=auto$' '$dest/deploy/.env'"

rm "$dest/deploy/.env"
set +e
TEAMAI_RSYNC_DEST="$dest" bash "$repo/deploy/deploy.sh" test-alias > "$tmp/out4" 2>&1
code=$?
set -e
check "주소 없이 처음이면 멈추고 안내(3)" "[ $code = 3 ]"

mock="$tmp/bin"
real_rsync="$(command -v rsync)"
mkdir -p "$mock"
cat > "$mock/ssh" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
[[ $# -eq 2 && "$1" == test-alias ]]
cd() {
  if [[ "$1" == "$HOME/team-ai" ]]; then
    builtin cd -- "$TEAMAI_TEST_DEPLOY_ROOT"
  else
    builtin cd -- "$1"
  fi
}
export -f cd
exec bash -c "$2"
MOCK
cat > "$mock/rsync" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
case "${!#}" in
  test-alias:team-ai/*) exit 0 ;; # 앞선 파일 복사 시험에서 만든 배포 폴더를 재사용한다.
esac
exec "$TEAMAI_TEST_RSYNC" "$@"
MOCK
cat > "$mock/docker" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
if [[ "$1" != compose ]]; then
  case "$1 $2" in
    'exec fixture-server') [[ "$TEAMAI_TEST_AOT_EXIT" == 0 && -f "$TEAMAI_TEST_COMPOSE_CALLS.baked" ]] ;;
    'logs --since') echo '[main] d.t.TeamAiServerApplication : Started TeamAiServerApplication in 5.79 seconds' ;;
    'inspect --format')
      if [[ "${!#}" == fixture-server ]]; then echo 2026-12-03T00:00:00Z; else echo "$TEAMAI_TEST_AOT_EXIT"; fi ;;
    *)
      printf '%s\n' "$*" | sed -E 's/(PASSWORD=)[^ ]+/\1[fixture]/g' >> "$TEAMAI_TEST_COMPOSE_CALLS"
      case "$1 $2" in
        'image inspect') printf 'fixture-%s\n' "${!#}" ;;
        'cp '*) if [[ "$2" == *:/tmp/teamai.aot ]]; then printf 'cache fixture' > "$3"; fi ;;
        'commit '*) touch "$TEAMAI_TEST_COMPOSE_CALLS.baked" ;;
      esac ;;
  esac
  exit
fi
[[ "$1 $2 $3 $4 $5" == 'compose --env-file deploy/.env -f deploy/compose.prod.yaml' ]]
shift 5
model=base
if [[ "$1" == -f && "$2" == deploy/observability/compose.yaml ]]; then
  [[ "$2" == deploy/observability/compose.yaml ]]
  model=overlay
  shift 2
  if [[ "$1" == -f && "$2" == deploy/observability/https.compose.yaml ]]; then
    [[ "$2" == deploy/observability/https.compose.yaml ]]
    model=https
    shift 2
  fi
fi
while [[ $# -ge 2 && "$1" == -f && "$2" == deploy/sites/local/*/compose.yaml ]]; do
  site_name="${2#deploy/sites/local/}"
  site_name="${site_name%/compose.yaml}"
  model+="+$site_name"
  shift 2
done
printf '%s %s\n' "$model" "$*" >> "$TEAMAI_TEST_COMPOSE_CALLS"
case "$*" in
  'ps --all --services --orphans')
    if [[ "$TEAMAI_TEST_SERVICES" == unavailable ]]; then exit 1; fi
    printf '%s\n' "$TEAMAI_TEST_SERVICES" ;;
  'config --quiet') [[ "$model" == base* || "$TEAMAI_TEST_GRAFANA_READY" == yes ]] ;;
  'config --format json')
    mode=on
    profiles=''
    if grep -qx TEAMAI_AOT=off deploy/.env; then mode=off; fi
    if [[ "$model" == overlay* || "$model" == https* ]]; then profiles=observability; fi
    printf '{"x-teamai-aot":"%s","services":{"server":{"image":"teamai/server:local","mem_limit":"1610612736","environment":{"SPRING_PROFILES_INCLUDE":"%s"}},"postgres":{"image":"teamai/postgres:17.12","mem_limit":"1073741824"}}}\n' "$mode" "$profiles" ;;
  build)
    printf '%s build BUILDX_NO_DEFAULT_ATTESTATIONS=%s\n' "$model" "${BUILDX_NO_DEFAULT_ATTESTATIONS:-}" >> "$TEAMAI_TEST_COMPOSE_CALLS" ;;
  'up -d --no-build') [[ "$COMPOSE_REMOVE_ORPHANS" == false ]] ;;
  'ps -q server') echo fixture-server ;;
  ps) ;;
  *) exit 1 ;;
esac
MOCK
cat > "$mock/curl" <<'MOCK'
#!/usr/bin/env bash
printf '{"status":"UP"}\n'
MOCK
printf '#!/usr/bin/env bash\nexit 0\n' > "$mock/flock"
chmod +x "$mock/ssh" "$mock/rsync" "$mock/docker" "$mock/curl" "$mock/flock"

sleep() {
  case "${TEAMAI_TEST_WAIT:-}" in
    timeout) SECONDS=180 ;;
    interrupt) kill -TERM "$$" ;;
    *) command sleep "$@" ;;
  esac
}
export -f sleep

run_deploy() {
  local scenario="$1" services="$2" grafana_ready="$3"
  shift 3
  PATH="$mock:$PATH" TEAMAI_RSYNC_DEST= TEAMAI_REMOTE_DIR=team-ai TEAMAI_HOST=team.example.test \
    TEAMAI_TEST_RSYNC="$real_rsync" TEAMAI_TEST_DEPLOY_ROOT="$dest" \
    TEAMAI_TEST_COMPOSE_CALLS="$tmp/$scenario.calls" TEAMAI_TEST_SERVICES="$services" \
    TEAMAI_TEST_GRAFANA_READY="$grafana_ready" TEAMAI_TEST_AOT_EXIT="${aot_exit:-0}" \
    TEAMAI_TEST_WAIT="${aot_wait:-}" COMPOSE_REMOVE_ORPHANS=true BUILDX_NO_DEFAULT_ATTESTATIONS=0 \
    bash "$repo/deploy/deploy.sh" test-alias "$@" > "$tmp/$scenario.out" 2>&1
}

run_deploy default $'caddy\npostgres\nserver\ngrafana-backup' no
check "기본 배포는 새 이미지를 준비한 뒤 서비스 교체" "grep -qx 'base build' '$tmp/default.calls' && grep -qx 'base up -d --no-build' '$tmp/default.calls'"
check "원격 Compose 빌드에서 기본 attestation을 끔" "grep -Fxq 'base build BUILDX_NO_DEFAULT_ATTESTATIONS=1' '$tmp/default.calls'"
check "기본으로 새 이미지의 기동을 훈련" "grep -Eq '^run .* --train$' '$tmp/default.calls' && grep -qx 'AOT 캐시 사용 · Spring 기동 5.79초' '$tmp/default.out'"
check "훈련과 캐시 준비가 서비스 교체보다 먼저 끝남" "awk '/^base build$/ {built=1} /^commit / {cached=built} /^base up / {deployed=cached} END {exit !deployed}' '$tmp/default.calls'"
check "임시 내부망과 임시 볼륨만 사용하고 호스트에 포트를 열지 않음" "grep -Eq '^network create --internal teamai-aot-' '$tmp/default.calls' && grep -Eq '^run .*--network teamai-aot-.*source=teamai-aot-.*-data,target=' '$tmp/default.calls' && ! grep -Eq '^run .*(--publish| -p |--env-file)' '$tmp/default.calls'"

check_cleanup() {
  local calls="$1" name
  name="$(sed -n 's/^network create --internal \(teamai-aot-.*\)$/\1/p' "$calls")"
  [[ -n "$name" ]] && grep -Fxq "rm -fv $name-server $name-db $name-image" "$calls" &&
    grep -Fxq "volume rm $name-data" "$calls" && grep -Fxq "network rm $name" "$calls"
}
check "훈련 성공 후 생성한 임시 자원을 이름으로 정리" "check_cleanup '$tmp/default.calls'"
check "기본 배포는 기본 Compose 검증과 배포만 실행" "grep -qx 'base config --quiet' '$tmp/default.calls' && grep -qx 'base up -d --no-build' '$tmp/default.calls' && ! grep -Eq '^(overlay|https) ' '$tmp/default.calls'"

cp "$dest/deploy/.env" "$tmp/aot-on.env"
sed 's/^TEAMAI_AOT=.*/TEAMAI_AOT=off/' "$tmp/aot-on.env" > "$dest/deploy/.env"
run_deploy aot_off '' no
check "TEAMAI_AOT=off면 임시 자원 없이 배포" "! grep -Eq '^(run|network|volume|commit) ' '$tmp/aot_off.calls' && grep -qx 'base up -d --no-build' '$tmp/aot_off.calls' && grep -qx 'AOT 캐시 미사용 · Spring 기동 5.79초' '$tmp/aot_off.out'"
cat "$tmp/aot-on.env" > "$dest/deploy/.env"

aot_exit=1 run_deploy aot_failed '' no
check "훈련이 실패해도 경고 후 캐시 없이 배포" "grep -q '^경고: AOT 훈련에 실패' '$tmp/aot_failed.out' && ! grep -q '^commit ' '$tmp/aot_failed.calls' && grep -qx 'base up -d --no-build' '$tmp/aot_failed.calls' && grep -qx 'AOT 캐시 미사용 · Spring 기동 5.79초' '$tmp/aot_failed.out'"
check "훈련 실패 후에도 생성한 임시 자원을 정리" "check_cleanup '$tmp/aot_failed.calls'"

aot_exit=running aot_wait=timeout run_deploy aot_timeout '' no
check "훈련 시간 제한을 넘겨도 정리한 뒤 배포" "check_cleanup '$tmp/aot_timeout.calls' && grep -q '^경고: AOT 훈련' '$tmp/aot_timeout.out' && grep -qx 'base up -d --no-build' '$tmp/aot_timeout.calls'"

aot_exit=running aot_wait=interrupt run_deploy aot_interrupted '' no
check "훈련 프로세스가 TERM을 받아도 임시 자원을 정리" "check_cleanup '$tmp/aot_interrupted.calls' && ! grep -q '^commit ' '$tmp/aot_interrupted.calls'"

run_deploy opt_in '' yes --with-observability
check "명시한 운영 관측 구성으로 검증·배포·상태 확인" "grep -qx 'overlay config --quiet' '$tmp/opt_in.calls' && grep -qx 'overlay up -d --no-build' '$tmp/opt_in.calls' && grep -qx 'overlay ps' '$tmp/opt_in.calls'"
check "관측 구성이면 같은 메모리 한도와 관측 프로필로 훈련" "grep -Eq '^run .*--memory 1610612736 .*SPRING_PROFILES_INCLUDE=observability.* --train$' '$tmp/opt_in.calls'"

run_deploy existing $'caddy\npostgres\nserver\nalloy' yes
check "기존 관측이 있으면 기본 호출에서도 관측 구성 유지" "grep -qx 'base ps --all --services --orphans' '$tmp/existing.calls' && grep -qx 'overlay up -d --no-build' '$tmp/existing.calls' && ! grep -q '^base up ' '$tmp/existing.calls'"

check "관측 설정이 불완전하면 배포 중단" "! run_deploy missing_setting prometheus no && grep -qx 'overlay config --quiet' '$tmp/missing_setting.calls' && ! grep -q ' up ' '$tmp/missing_setting.calls'"
check "기존 서비스 조회가 실패하면 배포 중단" "! run_deploy failed_discovery unavailable yes && ! grep -q ' up ' '$tmp/failed_discovery.calls'"
check "알 수 없는 옵션은 원격 실행 전 거부" "! run_deploy bad_flag '' yes --observability && [ ! -e '$tmp/bad_flag.calls' ]"

{
  sed '/^TEAMAI_GRAFANA_HOST=/d' "$dest/deploy/.env"
  printf '\nTEAMAI_GRAFANA_HOST=observe.example.test\n'
} > "$tmp/https.env"
cat "$tmp/https.env" > "$dest/deploy/.env"

check "Grafana 주소가 설정되면 기존 관측 서비스나 추가 옵션 없이 HTTPS 구성 적용" "run_deploy https $'caddy\npostgres\nserver' yes && grep -qx 'https config --quiet' '$tmp/https.calls' && grep -qx 'https up -d --no-build' '$tmp/https.calls' && grep -qx 'https ps' '$tmp/https.calls' && ! grep -Eq '^(base|overlay) up ' '$tmp/https.calls'"
check "Grafana HTTPS 인증 설정이 불완전하면 배포 중단" "! run_deploy missing_https_auth '' no && grep -qx 'https config --quiet' '$tmp/missing_https_auth.calls' && ! grep -q ' up ' '$tmp/missing_https_auth.calls'"

mkdir -p "$dest/deploy/sites/local/beta" "$dest/deploy/sites/local/alpha"
printf '# beta\n' > "$dest/deploy/sites/local/beta/compose.yaml"
printf '# alpha\n' > "$dest/deploy/sites/local/alpha/compose.yaml"
printf 'extra.example.com {\n}\n' > "$dest/deploy/sites/local/alpha/Alpha.Caddyfile"
TEAMAI_RSYNC_DEST="$dest" TEAMAI_HOST=team.example.test bash "$repo/deploy/deploy.sh" test-alias > "$tmp/out_local_sync" 2>&1
check "rsync --delete 시 deploy/sites/local 보존" "[ -f '$dest/deploy/sites/local/alpha/compose.yaml' ] && [ -f '$dest/deploy/sites/local/alpha/Alpha.Caddyfile' ] && [ -f '$dest/deploy/sites/local/beta/compose.yaml' ]"
check "Grafana HTTPS와 로컬 추가 사이트를 정렬 순서로 함께 배포" "run_deploy both '' yes && grep -Fxq 'https+alpha+beta up -d --no-build' '$tmp/both.calls'"
sed '/^TEAMAI_GRAFANA_HOST=/d' "$dest/deploy/.env" > "$tmp/local_only.env"
cat "$tmp/local_only.env" > "$dest/deploy/.env"
check "로컬 추가 사이트만 정렬 순서로 배포" "run_deploy local_only '' no && grep -Fxq 'base+alpha+beta up -d --no-build' '$tmp/local_only.calls'"

exit $fail
