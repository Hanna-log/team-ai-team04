# 시작하기와 설치

> 팀장이 키트를 넣고, 팀원은 명령 하나로 기록을 켜요.

## 무엇을 하나

팀 저장소에 team-ai 키트(훅 파일들)를 넣고, 팀원마다 자기 컴퓨터에서 설정 명령을 한 번 실행하면 작업 기록이 서버로 가기 시작해요. 웹의 **시작하기** 화면은 내 운영체제(Windows Git Bash 또는 macOS)와 AI 사용 여부에 맞춰 할 일을 단계별로 보여 주고, 실제로 기록이 도착했는지도 알려 줘요.

## 누구에게 좋은가

- **AI를 쓰는 팀원:** 설정 명령이 이 컴퓨터의 `claude`·`codex`·`agy`를 찾아 할 일을 알려 줘요. 그다음은 평소처럼 AI를 켜면 기록이 쌓여요.
- **AI를 안 쓰는 팀원:** AI 없이도 git 훅만으로 시작할 수 있어요. 커밋·브랜치 이동·pull 때 바뀐 파일 경로가 기록돼요. IntelliJ를 쓰면 [IntelliJ 확장](12-intellij.md)도 깔 수 있어요(선택).

## 어떻게 쓰나

**팀장(한 번):**

1. team-ai 저장소에서 `bash scripts/install-kit.sh <팀 저장소 경로>`를 실행하고, 화면에 나온 `git add …` 명령으로 커밋해요.
2. 웹에서 팀 키로 접속해 **설정 → 팀·키 관리**에서 팀원을 추가해요. 키가 한 번만 보이니 **키 파일 받기**로 받은 파일과 설정 명령을 그 팀원에게 개인 대화로만 보내요.
3. **시작하기 링크 복사**로 안내 주소도 함께 보내요.

**팀원:**

1. 키트가 들어간 브랜치를 받아요(`git pull`).
2. 팀장에게 개인 대화로 받은 키 파일(`teamai-key-<이름>.txt`)을 내려받고, 팀 저장소 맨 위 폴더에서 실행해요.

   ```bash
   # macOS·Linux
   bash .teamai/setup.sh --server https://<주소> --web https://<주소> --key-file ~/Downloads/teamai-key-<이름>.txt
   # Windows(Git Bash)
   bash .teamai/setup.sh --server https://<주소> --web https://<주소> --key-file /c/Users/<사용자>/Downloads/teamai-key-<이름>.txt
   ```

   끝나면 받은 키 파일을 지울지 물어요. `--delete-key-file`을 붙이면 바로 지워요. 키 문자열만 받았다면 `--key tai_m_…`도 되지만, 키가 셸 기록에 남을 수 있어 경고가 나와요.

3. `bash .teamai/setup.sh --check`로 진단하고, 웹 **시작하기**에서 **수신 상태 새로고침**을 눌러요. **진단만 도착**이면 연결된 거예요.
4. 평소처럼 커밋하거나 AI 작업을 시작하면 **실제 첫 기록 도착**이 보여요.

- Windows는 꼭 **Git Bash**에서 실행해요. Python 3도 필요해요. 막히면 [문제 해결](troubleshooting.md)을 봐요.
- 다시 실행해도 안전해요. 키는 화면에 끝 4글자만 보여요.
- **설정 → 기록 연결 확인**에서는 내 키로 도착한 최근 이벤트를 볼 수 있어요.

## 화면 캡처

![키를 넣어 접속하는 화면](../../design/screenshots/01-connect-light.png)

![기록 연결 확인 화면](../../design/screenshots/03-connection-check-light.png)
