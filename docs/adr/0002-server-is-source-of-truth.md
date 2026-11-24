# 기록 원본은 서버(PostgreSQL)에 두고 저장소에는 설정과 규칙만 둔다

세션·이벤트 기록의 단일 원본(source of truth)은 서버의 PostgreSQL 데이터베이스로 두며, Git 저장소에는 공용 규칙(`AGENTS.md`, `CLAUDE.md`, `docs/agents/`), 프로젝트 기준(`.teamai/standards.md`), 기록 키를 뺀 훅 설정(`.claude/settings.json`, `.teamai/hooks/`), 내보낸 보고서만 커밋한다. 향후 실시간 파일 겹침 경고, 교차 리뷰, 알림 봇을 제공하려면 팀원의 푸시 여부와 무관하게 서버가 최신 작업 상태를 즉시 알고 있어야 하기 때문이다.

## Considered Options

- **저장소 파일에 기록 커밋**: 작업할 때마다 로그 충돌과 불필요한 커밋 이력이 쌓이고, 푸시 전에는 다른 팀원의 작업을 알 수 없다.
- **git notes 또는 별도 브랜치 저장**: 기본 `git pull/push` 흐름에서 누락되기 쉽고, 실시간 질의·집계와 권한별 원문 격리를 구현하기 어렵다.
