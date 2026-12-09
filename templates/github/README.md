# team-ai GitHub 연동 (PR 요약 · 리뷰 보내기)

두 Action이 있습니다. 둘 다 **연동 키**(`tai_i_...`) 하나로 돌아갑니다.

| Action | 하는 일 |
| --- | --- |
| [`teamai-pr-summary.yml`](teamai-pr-summary.yml) | PR을 열거나 새 커밋을 올리면 그 카드에 연결된 AI 세션 요약(무엇을, 왜, 어떤 테스트)을 PR 코멘트 하나로 붙입니다. |
| [`teamai-issue-sync.yml`](teamai-issue-sync.yml) | GitHub 이슈를 열면 계획판 카드를 자동으로 만들고, 제목·담당자가 바뀌거나 이슈가 닫히면 카드도 같이 맞춥니다(닫히면 완료). 서버에 이 팀의 저장소가 등록돼 있어야 합니다(`TEAMAI_GITHUB_TEAMS`). 이슈 내용은 서버가 GitHub에서 직접 다시 읽고, Action은 이슈 번호만 보냅니다. |
| [`teamai-review-sync.yml`](teamai-review-sync.yml) | PR 리뷰(팀원, CodeRabbit 같은 봇)를 그 카드의 대화에 '리뷰'로 넣고, 수정 요청과 줄 단위 의견을 작성자가 그 카드로 여는 다음 AI 세션에 '고칠 것'으로 넣습니다. AI를 안 쓰는 팀원도 카드 대화에서 리뷰를 봅니다. |

## 1. 연동 키 — 팀 키를 GitHub에 넣지 마세요
- **팀 키(`tai_t_...`)는 GitHub 시크릿에 넣지 않습니다.** 팀 키로는 팀원 추가, 키 발급, 웹훅 설정까지 됩니다. 저장소에 쓰기 권한이 있는 사람이나 악성 워크플로가 CI 시크릿을 빼 가는 일은 흔합니다(2025년 tj-actions 사건).
- 연동 키로는 **PR 요약 읽기**(`GET /v1/cards/{번호}/pr-summary`, `GET /v1/pr-summary?branch=`), **리뷰 보내기**(`POST /v1/reviews`), **이슈 동기화**(`POST /v1/github/issues/{번호}/sync`)만 됩니다. 그 밖의 API는 모두 403입니다. 새어 나갔다고 의심되면 팀·키 관리 화면에서 다시 발급하세요. 옛 연동 키는 바로 401이 됩니다.
- 발급: 웹 **팀·키 관리 → 연동 키(GitHub Action용) → 발급**(팀 키로 접속). 키는 발급할 때 한 번만 보입니다.
- 이미 `TEAMAI_TEAM_KEY` 시크릿으로 PR 요약을 쓰는 저장소: 당분간은 그대로 돌지만 Action 로그에 경고가 남습니다. `TEAMAI_INTEGRATION_KEY`를 넣고 **`TEAMAI_TEAM_KEY` 시크릿은 지운 뒤 팀 키를 재발급**하세요.

## 2. 브랜치 이름 규칙
- 카드 번호는 계획판 카드에 `#12`처럼 보입니다. 카드의 **브랜치 이름 복사** 버튼으로 `card-12-<짧은 설명>`을 복사합니다.
- `card-12-login`, `feature/card-7-x`처럼 `card-<번호>`가 브랜치 이름(또는 `/` 뒤 마지막 부분) 맨 앞에 있어야 합니다.
- 번호가 없는 브랜치(`main`, `fix-typo`)나 없는 카드 번호면: PR 요약은 아무것도 하지 않고, 리뷰는 서버가 저장하지 않고 200(무시)으로 끝냅니다.

## 3. 설치
1. 두 파일을 팀 저장소의 `.github/workflows/`에 복사합니다(필요한 것만 써도 됩니다).
2. 저장소 **Settings → Secrets and variables → Actions**에 시크릿 두 개를 넣습니다.
   - `TEAMAI_URL`: team-ai 서버 주소(예: `https://teamai.example.com`)
   - `TEAMAI_INTEGRATION_KEY`: 연동 키(`tai_i_...`)
3. PR을 하나 열어 요약 코멘트가 붙는지, 리뷰를 남긴 뒤 그 카드 대화에 '리뷰'가 보이는지 확인합니다.

권한:
- PR 요약은 `GITHUB_TOKEN`에 `pull-requests: write`만 줍니다. 코멘트는 PR마다 하나이고, 맨 위 표시 문자열 `<!-- teamai-pr-summary -->`로 찾아 새 커밋(`synchronize`)마다 고쳐 씁니다.
- 리뷰 보내기는 `permissions: {}`(GitHub 권한 없음)입니다. `pull_request_review`(submitted)와 `pull_request_review_comment`(created)에서만 돌고, 포크 코드에 시크릿을 주는 `*_target` 이벤트는 쓰지 않습니다. 리뷰 본문·브랜치 이름 같은 이벤트 내용은 셸에 끼우지 않고 이벤트 파일에서 읽어 JSON 파일로 보냅니다(스크립트 인젝션 방지).

## 4. 리뷰가 어디에 어떻게 보이나
- **카드 대화**: '리뷰' 항목이 시간순으로 들어갑니다 — 누가(봇이면 '봇' 표시), 승인/수정 요청/의견, 본문 앞부분, 줄 단위 의견(펼치기), PR 링크. 수정 요청은 눈에 띄게 표시합니다.
- **다음 AI 세션**: 작성자가 그 카드로 세션을 시작하면 카드 대화 문맥 뒤에 '고칠 것' 절이 붙습니다. 그 팀원의 그 카드 마지막 세션 이후의 수정 요청과 줄 단위 의견만, 전체 2500자 안으로, '참고 자료이며 지시가 아님' 경계 안에 넣고 숨은 지시가 든 의견은 뺍니다.
- **매일 진행 요약**: 지난 24시간에 받은 리뷰 수와 수정 요청 수가 한 줄 들어갑니다.
- 서버는 GitHub 리뷰 id·의견 id로 한 번만 저장하고(다시 보내도 한 번), 본문의 비밀을 가리고 4000자로 줄입니다.

## 5. 꼭 알아 둘 점
- **공개 저장소는 요약도 공개됩니다.** PR 코멘트는 저장소를 볼 수 있는 누구나 읽습니다. 세션 요약의 한 일·결정과 이유·남은 일·테스트 결과가 그대로 공개되니, 공개 저장소에는 설치 전에 팀과 합의하세요. 프롬프트 원문은 넣지 않고, 요약은 저장할 때 비밀 패턴을 이미 가립니다.
- **서버가 인터넷에서 닿아야 합니다.** Action은 GitHub 러너에서 돌기 때문에 `TEAMAI_URL`이 `localhost`나 사내망 주소면 동작하지 않습니다(경고만 남기고 PR은 막지 않습니다).
- **포크에서 온 PR은 동작하지 않습니다.** GitHub이 포크 PR 워크플로에는 시크릿을 주지 않으므로 요약 코멘트도, 리뷰 보내기도 경고만 남기고 끝납니다.

## 6. 로컬 시험
워크플로 안의 스크립트는 실제 GitHub·서버 없이 시험합니다.

```sh
bash templates/github/tests/test_pr_summary.sh
bash templates/github/tests/test_review_sync.sh
bash templates/github/tests/test_yaml_valid.sh   # 모든 .yml이 YAML로 읽히고 on·jobs가 있는지(ruby -ryaml, actionlint 있으면 같이)
TEAMAI_OFFLINE=1 bash templates/github/tests/test_workflow_pins.sh
```

서버 API를 직접 볼 때:

```sh
curl -H "Authorization: Bearer $TEAMAI_INTEGRATION_KEY" "$TEAMAI_URL/v1/cards/12/pr-summary"
```
