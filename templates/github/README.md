# team-ai PR 요약 GitHub Action 설치

PR을 열거나 새 커밋을 올리면, 브랜치 이름의 카드 번호로 계획판 카드를 찾아 그 카드에 연결된 AI 세션 요약(무엇을, 왜, 어떤 테스트)을 PR 코멘트 하나로 붙입니다. 리뷰어는 코드와 함께 팀원 AI가 한 일과 결정 이유를 바로 봅니다.

## 1. 브랜치 이름 규칙
- 카드 번호는 계획판 카드에 `#12`처럼 보입니다. 카드의 **브랜치 이름 복사** 버튼으로 `card-12-<짧은 설명>`을 복사합니다.
- `card-12-login`, `feature/card-7-x`처럼 `card-<번호>`가 브랜치 이름(또는 `/` 뒤 마지막 부분) 맨 앞에 있어야 합니다.
- 번호가 없는 브랜치(`main`, `fix-typo`)는 Action이 아무것도 하지 않고 조용히 끝납니다.

## 2. 설치
1. [`teamai-pr-summary.yml`](teamai-pr-summary.yml)을 팀 저장소의 `.github/workflows/teamai-pr-summary.yml`로 복사합니다. 파일 하나면 됩니다.
2. 저장소 **Settings → Secrets and variables → Actions**에 시크릿 두 개를 넣습니다.
   - `TEAMAI_URL`: team-ai 서버 주소(예: `https://teamai.example.com`)
   - `TEAMAI_TEAM_KEY`: 팀 키(`tai_t_...`). 기록 키(`tai_m_...`)는 403으로 거절됩니다.
3. PR을 하나 열어 코멘트가 붙는지 확인합니다.

Action은 `GITHUB_TOKEN`에 `pull-requests: write` 권한만 줍니다. 코멘트는 PR마다 하나이고, 맨 위 표시 문자열 `<!-- teamai-pr-summary -->`로 찾아 새 커밋(`synchronize`)마다 고쳐 씁니다.

## 3. 꼭 알아 둘 점
- **공개 저장소는 요약도 공개됩니다.** PR 코멘트는 저장소를 볼 수 있는 누구나 읽습니다. 세션 요약의 한 일·결정과 이유·남은 일·테스트 결과가 그대로 공개되니, 공개 저장소에는 설치 전에 팀과 합의하세요. 프롬프트 원문은 넣지 않고, 요약은 저장할 때 비밀 패턴을 이미 가립니다.
- **서버가 인터넷에서 닿아야 합니다.** Action은 GitHub 러너에서 돌기 때문에 `TEAMAI_URL`이 `localhost`나 사내망 주소면 요약을 받지 못합니다(경고만 남기고 PR은 막지 않습니다).
- 포크에서 온 PR에는 GitHub가 시크릿을 주지 않으므로 코멘트가 붙지 않습니다.

## 4. 로컬 시험
워크플로 안의 스크립트(카드 번호 읽기, 코멘트 본문 만들기, 기존 코멘트 찾기)는 실제 GitHub 없이 시험합니다.

```sh
bash templates/github/tests/test_pr_summary.sh
```

서버 API를 직접 볼 때:

```sh
curl -H "Authorization: Bearer $TEAMAI_TEAM_KEY" "$TEAMAI_URL/v1/cards/12/pr-summary"
```
