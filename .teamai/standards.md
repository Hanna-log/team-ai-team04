# team-ai 프로젝트 기준 (standards)

이 파일은 `team-ai` 저장소의 기술 스택, 모듈 경계, 보안·개인정보 규칙을 정의합니다. 저장소에서 작업하는 사람과 코딩 에이전트 모두 이 기준을 따릅니다.

## 1. 기술 스택 및 고정 버전

### 서버 (`server/`)
- **Java**: 25 (LTS) — Gradle toolchain(`JavaLanguageVersion.of(25)`)으로 고정
- **Gradle**: 9.9.2 (Wrapper 사용, `./gradlew`)
- **Spring Boot**: 4.2.0
- **Spring Modulith**: 2.2.0
- **ArchUnit**: 1.5.1
- **Database**: PostgreSQL 17 (`postgres:17`, 개발 `compose.yaml` 포트 `5433`, 테스트 Testcontainers)
- **Schema Migration**: Flyway (`server/src/main/resources/db/migration`)

### 웹 (`web/`)
- **Node.js**: 20.12.1 이상 (`>=20.12.0`, 로컬 Node 20.12.1 기준)
- **React**: 19.3.1 (`react`, `react-dom`)
- **TypeScript**: 5.8.3
- **Vite**: 6.4.6 (`@vitejs/plugin-react` 4.7.0)
- **Test**: Vitest 3.2.7 (`@testing-library/react` 16.x, `jsdom` 26.x)
- **Styling**: Tailwind CSS 4.3.5 (`tailwindcss`, `@tailwindcss/vite` 4.3.5), `tw-animate-css` 1.4.0 — [ADR 0008](../docs/adr/0008-tailwind-shadcn-ui.md)
- **UI 부품**: shadcn/ui CLI 4.23.0 (`shadcn`, 스타일 `base-nova`, 기본 바탕 Base UI `@base-ui/react` 1.9.0), `class-variance-authority` 0.7.1, `clsx` 2.1.1, `tailwind-merge` 3.7.1
- **아이콘**: `lucide-react` 1.79.0 (shadcn 기본값)
- **글꼴**: `pretendard` 1.3.9(dynamic subset), `@fontsource-variable/jetbrains-mono` 5.3.0 — 같은 주소에서 내려준다, [ADR 0016](../docs/adr/0016-self-hosted-fonts.md)
- **경로 별칭**: `@/*` → `web/src/*` (Vite `resolve.alias` + `tsconfig` `paths`)
- **디자인 규칙**: [`docs/design.md`](../docs/design.md) — 웹 의존성은 `package.json`에 정확한 버전으로 고정한다(`^`·`~` 금지)

### 훅 (`.claude/`, `.teamai/hooks/`)
- **대상 에이전트 (1단계)**: Claude Code (`PreToolUse`, `SessionStart`, `UserPromptSubmit`, `PostToolUse`, `PostToolUseFailure`, `Stop`, `SessionEnd`)
- **런타임 의존성**: macOS·Linux 기본 도구(`bash`, `curl`, `python3`)만 사용, 추가 패키지 설치 없음
- **위험 git 명령 차단 가드레일 (`PreToolUse` · `Bash`)**: `.teamai/hooks/block-dangerous-git.sh`가 실행 전 `git push`, `git reset --hard`, `git clean -f`/`--force`, `git branch -D`(및 `-d`/`--delete`와 `-f`/`--force` 조합), `git checkout .`/`./`, `git restore .`/`./`를 감지하면 종료 코드 `2`와 안내 메시지로 차단한다(래퍼·셸 체인·서브셸·`bash -c`/`eval` 포함). 단, 작업 트리를 덮어쓰지 않는 스테이징 해제(`git restore --staged .`, `-S` 단독)와 `git` 하위 명령이 아닌 일반 인자·문자열(예: `git status && echo push`)은 허용한다.

## 2. 서버 모듈 아키텍처 규칙

패키지 루트는 `dev.teamai`이며 Spring Modulith로 기능별 모듈을 나눕니다.

1. `dev.teamai.common` — 공용 예외(`ApiException`), 비밀 마스킹(`SecretMasker`), 웹 오류 처리 및 CORS 설정. 다른 모듈에 의존하지 않는다.
2. `dev.teamai.team` — 팀·팀원·키 관리 및 인증 해석(`TeamService`, `Caller`). `common`에만 의존한다.
3. `dev.teamai.ingest` — 훅 이벤트 수신·저장 및 도메인 이벤트(`AgentEventRecorded`) 발행. `common`, `team`에만 의존한다.
4. `dev.teamai.session` — `AgentEventRecorded`를 구독해 세션·바뀐 파일·테스트 실행을 집계하고 요약 저장 및 조회 API를 제공. `common`, `team`, `ingest`에만 의존한다.
5. `dev.teamai.board` — 계획판의 작업 카드(담당자, 마감일, 건드릴 파일 범위, 상태 4가지) 만들기·옮기기·조회(`BoardService`). 담당자의 AI 세션 연결 상태는 `SessionService`로 읽는다. `common`, `team`, `session`에만 의존한다.
6. `dev.teamai.observability` — 팀 관측 설정, 수집 전용 키, 앱의 30초 지표와 보관 기한. `common`, `team`에만 의존한다.
7. `dev.teamai.home` — 홈(오늘) 화면 묶음 API(`HomeService`)와 '나에게 온 것' 처리 표시. `common`, `team`, `session`, `board`, `rules`에만 의존하고, 다른 모듈은 `home`에 의존하지 않는다([ADR 0016](../docs/adr/0016-self-hosted-fonts.md)).
8. `dev.teamai.search` — 기록 검색 API(`SearchService`). 저장하는 것 없이 세션·파일·원문·카드·댓글·리뷰·카드 활동 표를 읽기 전용 SQL로 훑는다(`pg_trgm`, V27). Java로는 `common`, `team`에만 의존하고, 다른 모듈은 `search`에 의존하지 않는다([ADR 0017](../docs/adr/0017-record-search-pg-trgm.md)).
9. `dev.teamai.teamdata` — 팀 데이터 내보내기(zip), 삭제 예정 30일 지난 팀의 실제 삭제, 원문 보존 기간 정리. `common`, `team`, `ingest`에만 의존하고 여러 모듈의 표를 SQL로 다루며, 다른 모듈은 `teamdata`에 의존하지 않는다([ADR 0018](../docs/adr/0018-team-data-export-and-deletion.md)). 감사 기록(`AuditLog`)은 `team` 모듈에 있다.

### 계층·경계 제약 (자동 검사)
- `ApplicationModules.of(TeamAiServerApplication.class).verify()` 통과 필수
- `..web..` 컨트롤러는 `JpaRepository` 구현체·인터페이스와 `..internal..` 패키지를 직접 참조하지 않는다.
- `@Entity`와 `JpaRepository`는 반드시 각 모듈의 `..internal..` 패키지에 둔다.
- 다른 모듈의 `..internal..`이나 `..web..` 패키지를 참조하지 않는다.

### 아키텍처 칸 (검사 생성기 입력)
팀이 고른 구조를 아래 칸에 적으면 `python3 .teamai/hooks/arch_check.py`가 검사 테스트(`src/test/java/<basePackage>/architecture/…Test.java`)와 `.github/workflows/teamai-arch-check.yml`을 만든다. 칸을 읽는 코드는 `arch_check.read_config` 한 곳이다.
- `type`: `layered`(계층형: controller → service → repository 방향만, 순환 금지) 또는 `modules`(기능별 모듈: Spring Modulith `verify()`와 모듈 간 순환 금지)
- `basePackage`: 기본 패키지(예: `com.example.app`)
- 선택: `javaVersion`(기본 25), `archunitVersion`(기본 1.5.1), `springModulithVersion`(기본 2.2.0) — 위 1절 버전이 기본값이며 팀이 바꿀 수 있다.

```teamai-architecture
type: modules
basePackage: dev.teamai
```

## 3. 보안·프라이버시 규칙

- **원문 기본 비전송**: `.teamai/local.json`에 `"sharePrompts": true`(원문 공유)가 명시된 경우에만 `UserPromptSubmit`의 `prompt`(팀원이 AI에게 보낸 프롬프트만, AI의 답 제외)를 전송한다.
- **원문 팀 단위 공유**: 원문 공유를 켜고 저장된 원문은 같은 팀의 팀원과 팀 키로 함께 조회할 수 있으며(`GET /api/sessions/{id}`), 다른 팀에는 공개하지 않는다. 원문 공유가 꺼져 있으면 원문을 전송·저장하지 않는다.
- **이중 비밀 마스킹**: API 키 패턴(`sk-`, `ghp_`, `AKIA`, `xox*`, `AIza`, `tai_*`), JWT, `Bearer`, `password=`/`token=` 패턴, 긴 무작위 토큰, PEM 개인키는 훅 전송 전과 서버 저장 시 두 번 `[REDACTED]`로 가린다.
- **키 해시 저장**: 팀 키(`tai_t_...`), 개인 키(`tai_m_...`), 수집 전용 키(`tai_o_...`)는 발급 응답에서 단 한 번만 반환하고 DB에는 SHA-256 해시만 저장한다.
- **로컬 비밀 파일 커밋 금지**: `.teamai/key`, `.teamai/local.json`, `.teamai/outbox.jsonl`은 `.gitignore`에 유지한다.

## 4. 검증 기준

- 서버 변경 시 `./gradlew build` 실행 (Modulith verify + ArchUnit + Testcontainers PostgreSQL 통합 테스트 포함)
- 웹 변경 시 `cd web && npm test && npm run build` 실행
- 훅 변경 시 `sharePrompts` 기본값(미전송), 비밀 마스킹, 서버 중단 시 outbox 적재·재전송, 위험 git 명령 차단·허용 시나리오 확인
