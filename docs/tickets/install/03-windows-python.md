# 03: Windows 팀원도 설정 명령과 훅이 동작하게

**무엇을 만드나:** 키트가 파이썬을 `python3` 이름에만 기대지 않도록 공통 셸 함수(`.teamai/hooks/py.sh`)로 찾는다(`TEAMAI_PYTHON` → `local.json` `python` → `python3` → `python` → `py -3`, 후보마다 실제 실행해 파이썬 3인지 확인). `setup.sh`는 맨 앞에서 bash·파이썬 3·curl·git을 확인하고 없으면 설치 방법을 알려 주고 멈추며, 중간에 실패하면 어디서 멈췄는지 보여 준다. `bash .teamai/setup.sh --check`로 진단 결과를 한 번에 보여 준다. 키 셸 스크립트는 `.gitattributes`로 LF 고정.

**배경:** 운영 서버 로그(2026-11-27)에서 Windows 팀원의 기록 요청이 한 건도 없었다. `setup.sh`가 `set -eu`에서 `python3`(없거나 Store 별칭)로 local.json을 쓰다 멈춰 git 훅이 켜지지 않은 것으로 추정.

**막힘 관계:** [02](02-plugin-download-url.md) 다음

**상태:** `done`

## 완료 기준
- [x] `py.sh`: 찾는 순서·실행 확인(가짜 별칭 거르기), 찾은 경로를 `local.json` `python`에 저장
- [x] `send.sh`·`pre-edit.sh`·`summarize.sh`·`block-dangerous-git.sh`·`arch_stop`(새 `arch-stop.sh`, `.codex`·`.agents` 설정)가 `py.sh`로 파이썬을 부른다
- [ ] `.claude/settings.json`의 Stop 훅 `python3 …/arch_stop.py`를 `bash …/arch-stop.sh`로 바꾸기 — 에이전트 권한상 이 파일을 고치지 못해 남김(바꾸지 않아도 Windows에서는 구조 검사만 조용히 빠지고 기록은 됨)
- [x] `setup.sh`: 필수 도구 먼저 확인(한국어 설치 안내), 실패 위치 표시, Windows(MINGW/MSYS)에서 CRLF·실행 권한 확인
- [x] `setup.sh --check`: 키 끝 4글자, git 훅 경로, 파이썬, curl, 서버·웹 주소, 서버 연결, outbox 수, `CLAUDECODE`, 시험 이벤트 결과
- [x] `.gitattributes`(키트·저장소) `eol=lf`
- [x] README 'Windows 팀원'
- [x] 시험: `scripts/tests/test_install.sh`(python만, 가짜 python3 별칭, `py -3`만, 파이썬 없음, CRLF, `--check`), `.teamai/hooks/tests/test_windows_python.sh`(python3 없는 환경에서 HumanWork 전송), 기존 훅 시험 전부
