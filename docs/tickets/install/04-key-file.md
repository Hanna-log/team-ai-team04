# 04: 키 발급 때 키 파일로 받기

**무엇을 만드나:** 웹에서 개인 키를 발급·재발급하면 '키 파일 받기' 버튼으로 키 한 줄짜리 파일(`teamai-key-<팀원 이름>.txt`)을 브라우저 안에서 만들어 내려받는다. 설정 명령은 `--key-file <경로>`로 그 파일을 읽는다. `--key`는 남기되 셸 기록에 남을 수 있다는 경고를 보여 준다.

**배경:** 오너 결정(2026-12-01). `--key <키>`는 셸 기록·화면 공유에 키가 남는다.

**막힘 관계:** [03](03-windows-python.md) 다음

**상태:** `done`

## 완료 기준
- [x] 웹: 발급·재발급 화면에 '키 파일 받기'(파일 내용 = 키 + 줄바꿈, 안전한 파일 이름, 서버 요청 없음), `--key-file` 명령(macOS·Linux, Windows Git Bash 예시), 지우기·개인 대화 안내
- [x] 웹: '시작하기' 화면 설정 명령 안내가 키 파일 방식을 먼저, `--key`는 대안(접어 둠)
- [x] `setup.sh --key-file`: 첫 줄 앞뒤 공백·CRLF·BOM 제거, 모양 확인(팀 키 거절), 끝 4글자만 출력, 없음·빈 파일·모양 틀림 안내 후 멈춤, `/c/...`·`C:\...`(cygpath 있으면 그것)·`~`·한글 이름
- [x] 끝나면 지울지 묻기(대화형일 때만), `--delete-key-file`, `--key` 경고, `--key`·`--key-file` 같이 쓰면 멈춤
- [x] README 팀원 설치
- [x] 시험: `scripts/tests/test_install.sh`(89개), 웹 `setupCommand.test.ts`·`App.test.tsx`·`GettingStartedTab.test.tsx`

## 만든 것
- `.teamai/setup.sh`: `--key-file`, `--delete-key-file`, `resolve_key_path`(시험용 `TEAMAI_DRIVE_ROOT`)
- `web/src/setupCommand.ts`: `keyFileName`, `keyFileContent`, `downloadKeyFile`, `keyFilePaths`, `buildKeyFileSetupCommand`
- 대화형 "지울까요?" 물음은 tty가 필요해 자동 시험이 없다(수동 확인 대상).
