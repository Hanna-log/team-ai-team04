# 01: 쉬운 설치 (팀 키트 넣기와 팀원 설정 명령 하나)

**무엇을 만드나:** 팀장은 `scripts/install-kit.sh <팀 저장소>`로 키트(훅, 에이전트 설정, githooks, 공용 규칙 예시)를 한 번 넣고, 팀원은 `bash .teamai/setup.sh --server … --web … --key …` 명령 하나로 키·`local.json`·git 훅을 설정한다. 웹 팀·키 관리 화면은 키를 발급할 때 그 명령을 복사 버튼과 함께 보여 준다. 서버 주소·배포 방식은 다루지 않는다.

**막힘 관계:** 없음 — 바로 시작 가능

**상태:** `done`

## 완료 기준
- [x] `scripts/install-kit.sh`: 커밋할 키트 파일을 복사하고, 키·`local.json`은 복사하지 않고 `.gitignore`에 넣는다
- [x] 같은 파일이 이미 있으면 덮어쓰기 전에 `.teamai/backup-<시각>/`에 백업한다. 기존 `.claude/settings.json`·`.codex/hooks.json`·`.agents/hooks.json`은 지우지 않고 합친다
- [x] 다시 돌려도 결과가 같고, 바뀐 것이 없으면 백업을 만들지 않는다. 커밋할 파일을 알려 주고 커밋은 하지 않는다
- [x] `.teamai/setup.sh`: `.teamai/key`(권한 600), `local.json`(serverUrl·webUrl, 기존 값 유지), git 훅 켜기. `--key`가 없으면 묻는다
- [x] 이 컴퓨터의 claude·codex·agy를 찾아 할 일을 알려 주고, 하나도 없으면 "git 훅과 IntelliJ 확장만 있으면 돼요"
- [x] 기록 키로 `GET /api/me` 연결을 확인하고 결과를 알려 준다. 실패해도 설정은 남는다. 키는 끝 4글자만 보인다
- [x] IntelliJ 확장 받는 곳(`TEAMAI_PLUGIN_URL` 또는 저장소 안 zip 위치)을 알려 준다
- [x] 웹: 팀원 추가·키 재발급 뒤 설정 명령과 '복사' 버튼(서버 주소는 `VITE_TEAMAI_SERVER_URL`, 없으면 지금 주소, 개발 `:5173`이면 `:8080`)
- [x] README 설치 부분을 "팀장: 키트 넣기 → 팀원: 명령 하나" 순서로 다시 쓰고 손으로 하는 방법은 아래로 내린다
- [x] 시험: `bash scripts/tests/test_install.sh`, 기존 훅 시험, 웹 테스트·빌드
