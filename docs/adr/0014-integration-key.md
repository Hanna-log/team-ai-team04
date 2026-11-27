# 0014. GitHub Action에는 권한이 좁은 연동 키를 쓴다

- 상태: 채택 (2026-11-27)
- 관련: [ADR 0006](0006-bearer-keys-without-login.md), [review-context/02](../tickets/review-context/02-review-comments-to-card-and-session.md)

## 배경
PR 요약 Action은 팀 키(`tai_t_`)를 GitHub 시크릿에 넣었다. 팀 키로는 팀원 추가, 키 발급, 웹훅 설정까지 된다. 저장소 쓰기 권한자나 악성 워크플로가 CI 시크릿을 빼 가는 일은 흔하고(2025년 tj-actions), 리뷰 보내기 Action이 더해지면 시크릿을 쓰는 곳도 늘어난다.

## 결정
- 팀마다 **연동 키** 하나(`tai_i_` + 32자)를 둔다. 팀 키로만 발급·재발급·폐기하고, `team` 테이블에 SHA-256 해시와 접두사만 저장한다. 재발급·폐기하면 옛 키는 바로 401이다.
- 연동 키는 `TeamService.resolveIntegration`을 부르는 두 곳 — `GET /v1/cards/{번호}/pr-summary`, `POST /v1/reviews` — 에서만 `Caller.Kind.INTEGRATION`이 된다. 다른 모든 API가 쓰는 `TeamService.resolve`는 맞는 연동 키면 403, 틀리면 401을 돌려준다. 새 API가 생겨도 기본이 거절이다. 웹 로그인(`POST /api/session`)도 연동 키를 받지 않는다.
- `POST /v1/reviews`는 연동 키만 받는다. PR 요약은 옛 Action을 위해 팀 키도 당분간 받고, 템플릿은 `TEAMAI_TEAM_KEY`를 쓰면 경고를 남긴다.

## 결과
- GitHub에서 키가 새어도 할 수 있는 일은 그 팀 카드의 PR 요약 읽기와 리뷰 넣기뿐이다.
- 팀 키를 이미 GitHub에 넣은 저장소는 연동 키로 바꾸고 팀 키를 재발급해야 안전해진다(README에 안내).
- 키 종류가 셋(팀·기록·연동)이 된다. 연동 키를 여러 개 두거나 저장소별로 나누는 일은 필요할 때 다시 정한다.
