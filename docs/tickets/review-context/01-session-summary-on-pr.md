# 01: 세션 요약을 PR에 붙이기

**무엇을 만드나:** 팀원이 PR을 열면 그 브랜치와 연결된 작업 카드와 세션 요약(무엇을, 왜, 어떤 테스트)이 PR 코멘트로 붙어, 리뷰할 때 코드와 함께 볼 수 있다.

**막힘 관계:** `plan-board/04 카드로 세션 시작`

**상태:** `done`

## 결정할 거리
- PR과 작업 카드를 잇는 방법(예: 브랜치 이름에 카드 번호 포함)
- PR 코멘트를 붙이는 방식(GitHub Action 템플릿 또는 GitHub App)

## 결정 (오너, 2026-11-25)
- PR과 카드는 **브랜치 이름의 카드 번호**로 잇는다(`card-12-login`, `feature/card-7-x`). 카드 번호는 팀마다 1부터 늘어나며(V9), 기존 카드에도 만든 순서대로 매겼다.
- PR 코멘트는 **GitHub Action 템플릿**(`templates/github/teamai-pr-summary.yml`)으로 붙인다. 팀이 파일 하나를 복사하고 시크릿 `TEAMAI_URL`·`TEAMAI_TEAM_KEY`를 넣는다. GitHub App은 쓰지 않는다.
- 주된 쓰임: PR 리뷰어가 팀원 AI가 짠 코드의 무엇을·왜·어떤 테스트를 바로 본다.
- API: `GET /v1/cards/{number}/pr-summary`(키의 팀 안에서 찾음, 팀 키만, 기록 키 403) · `GET /api/teams/{teamId}/cards/by-number/{number}/pr-summary`(다른 팀 키 403). 프롬프트 원문은 넣지 않는다.
- 코멘트는 표시 문자열 `<!-- teamai-pr-summary -->`로 찾아 PR마다 하나만 고쳐 쓴다. 예시: `docs/design/pr-summary-example.md`.

## 완료 기준
- [x] PR이 열리면 브랜치와 연결된 작업 카드와 해당 세션 요약(무엇을, 왜, 어떤 테스트)이 PR 코멘트로 자동 작성된다.
- [x] 같은 PR에 새 커밋이나 세션이 추가되면 PR 코멘트가 최신 상태로 갱신된다.
