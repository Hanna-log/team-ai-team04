# 02: PR 리뷰 의견을 카드 대화와 다음 AI 세션에

**무엇을 만드나:** PR에 달린 리뷰(팀원, CodeRabbit 같은 봇)가 그 카드의 대화에 보이고, 작성자가 그 카드로 여는 다음 AI 세션에 '고칠 것'으로 들어간다. AI를 안 쓰는 팀원도 카드 대화에서 리뷰를 본다. 같이 PR 요약 Action이 GitHub에 팀 키를 두던 위험을 권한이 좁은 연동 키로 고친다.

**막힘 관계:** `review-context/01 세션 요약을 PR에`, `card-thread/01 카드 대화`, `security/01 배포 전 보안`

**상태:** `done`

## 결정 (오너, 2026-11-26·11-27)
- 리뷰는 **GitHub Action이 서버로 보낸다**(`templates/github/teamai-review-sync.yml`, GitHub App 없음). 배포 뒤 만든다. 실제 저장소 시험은 morca가 한다.
- GitHub에는 팀 키 대신 **연동 키**(`tai_i_`)를 둔다([ADR 0014](../../adr/0014-integration-key.md)). 팀 키로만 발급·재발급·폐기, 해시 저장, 재발급·폐기 즉시 옛 키 401. 연동 키로는 PR 요약 읽기와 리뷰 보내기만 되고 나머지는 403.
- 옛 `TEAMAI_TEAM_KEY` 시크릿은 PR 요약에서 당분간 받되 Action 로그에 경고를 남긴다. `POST /v1/reviews`는 연동 키만.
- 리뷰 API: `POST /v1/reviews` — PR 번호·주소, 브랜치, 리뷰 id, 작성자 로그인·종류, 상태(approved/changes_requested/commented), 본문, 줄 단위 의견(id·파일·줄·본문), 시각. 브랜치의 `card-N`으로 키의 팀 카드를 찾고 없으면 저장하지 않고 200(`ignored: true`). 리뷰 id·의견 id로 팀마다 한 번만 저장(V21 `pr_review`, `pr_review_comment`). 본문은 비밀을 가리고 4000자로 줄인다. `user.type=Bot`, `[bot]`으로 끝나는 로그인, `coderabbitai`는 봇.
- `pull_request_review_comment`(created)는 같은 리뷰 id 아래 줄 의견 하나로 보낸다(리뷰가 아직 없으면 '의견' 리뷰로 만든다).
- 다음 AI 세션: `GET /api/cards/{id}`(기록 키)의 `reviewTodos` — 그 팀원의 이 카드 마지막 끝난 세션 이후의 수정 요청 본문과 줄 단위 의견(없으면 전부), 최근 30개. 훅(`lib.py review_todos_section`)이 카드 대화 절 뒤에 '고칠 것' 절로 넣고 전체 2500자, 참고 자료 경계, 숨은 지시 검사를 지킨다.
- 매일 요약: 지난 24시간에 받은 리뷰 수와 수정 요청 수 한 줄('PR 리뷰').

## 완료 기준
- [x] 연동 키 발급·재발급·폐기(팀 키 전용, 한 번만 보임, 옛 키 바로 401)와 팀·키 관리 화면 '연동 키(GitHub Action용)' 칸
- [x] 연동 키는 PR 요약 읽기·리뷰 보내기만, 나머지 403(팀 경계 교차 점검 포함)
- [x] `POST /v1/reviews`: 카드 찾기, 카드 없으면 무시(200), 중복 막기, 비밀 가리기·길이 제한, 봇 표시
- [x] 카드 대화에 '리뷰' 항목(누가, 승인/수정 요청/의견, 본문 앞부분, 줄 의견 펼치기, PR 링크, 수정 요청 강조), 다른 팀 제외
- [x] 다음 AI 세션에 '고칠 것'(마지막 세션 이후만, 2500자, 경계·숨은 지시 검사)
- [x] 매일 요약에 리뷰 수·수정 요청 수
- [x] Action 템플릿: 두 이벤트, `pull_request_target` 없음, `permissions: {}`, 이벤트 내용은 파일로, 시크릿 없으면 경고만. PR 요약 템플릿은 `TEAMAI_INTEGRATION_KEY`
- [x] README(GitHub 연동, 포크 PR 안 됨, 팀 키를 GitHub에 넣지 말 것)

## 시험
- 서버: `ReviewIntegrationTest`, `TeamBoundaryIntegrationTest`(연동 키 줄 추가), `PrSummaryIntegrationTest`
- 훅: `bash .teamai/hooks/tests/test_review_todos.sh`
- 템플릿: `bash templates/github/tests/test_review_sync.sh`, `bash templates/github/tests/test_pr_summary.sh`, `TEAMAI_OFFLINE=1 bash templates/github/tests/test_workflow_pins.sh`
- 웹: `CardThreadPanel.test.tsx`(리뷰 항목), `IntegrationKeyCard.test.tsx`

## 남은 일
- 실제 GitHub 저장소 연결과 PR 시험(morca).
