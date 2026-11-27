# 02: 설정 명령의 IntelliJ 안내를 서버 내려받기 주소로

**무엇을 만드나:** 배포 스크립트가 확장 zip을 버전 없는 이름(`team-ai-intellij-latest.zip`·`.sha256`)으로도 올리고, `.teamai/setup.sh`는 `--server`가 있으면 "팀장에게 받기" 대신 `<서버>/downloads/team-ai-intellij-latest.zip` 주소와 받기·확인 명령을 보여 준다. 서버 코드는 바꾸지 않는다.

**막힘 관계:** [01](01-easy-install.md) 다음

**상태:** `done`

## 완료 기준
- [x] `deploy/deploy.sh`: 최신 버전 zip과 그 `.sha256`에 더해 `team-ai-intellij-latest.zip`과 `team-ai-intellij-latest.zip.sha256`(체크섬 안의 이름도 latest)을 올린다. 버전 붙은 파일은 그대로, 최신 zip을 고를 때 latest는 뺀다
- [x] `setup.sh`: `TEAMAI_PLUGIN_URL` → `local.json` `pluginUrl` → `--server`의 `/downloads/team-ai-intellij-latest.zip` 순서로 받는 곳을 정하고 `.sha256` 주소, `curl -fLO` 받기 명령, `shasum -a 256 -c` 확인 명령을 보여 준다
- [x] README 설치·체크섬 안내를 맞춘다
- [x] 시험: `bash scripts/tests/test_install.sh`(서버 주소 안내, 끝 `/` 정리, 우선순위 두 가지, 팀장 안내 안 함)
