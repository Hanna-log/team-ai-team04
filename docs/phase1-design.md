# team-ai 1단계 설계 문서 (기록 수집 MVP)

## 1. 목표 및 범위

학생 팀프로젝트(3~6명)에서 별도 앱 설치 없이 저장소에 커밋된 Claude Code 훅 설정만으로 세션 작업 기록을 서버로 수집하고, 웹 화면에서 팀원별 작업 타임라인과 연결 상태를 확인할 수 있는 1단계 MVP를 구현한다.

- **포함**: Claude Code 훅(`.claude/settings.json`, `.teamai/hooks/send.sh`, 백그라운드 요약), Spring Boot + Spring Modulith 서버(`server/`), 최소 React + Vite 웹(`web/`), Docker Compose PostgreSQL(`compose.yaml`), 프로젝트 기준(`.teamai/standards.md`, `CLAUDE.md`), README.
- **제외(다음 단계)**: 작업 카드, 겹침 경고, 교차 리뷰, 보고서, 알림 봇, Codex·Antigravity 훅, 배포·결제·로그인/OAuth.

## 2. 아키텍처 및 설계 결정

### 2.1 서버 모듈 구성 (`dev.teamai.*`)
Spring Modulith 2.2.0 기반 4개 모듈로 구성한다.

| 모듈 | 역할 | 허용 의존성 |
|---|---|---|
| `common` | `ApiException`, `SecretMasker`, 전역 오류 핸들러, CORS 설정 | 없음 |
| `team` | 팀 생성, 팀원 추가, 개인 키 발급/폐기, Bearer 키 해석(`Caller`) | `common` |
| `ingest` | `POST /v1/events`, `POST /v1/events/batch`, `GET /v1/events/recent`, `AgentEventRecorded` 발행 | `common`, `team` |
| `session` | `AgentEventRecorded` 동기 프로젝션(`SessionProjector`), 세션 목록/상세, 요약 저장(`POST /v1/sessions/{id}/summary`) | `common`, `team`, `ingest` |

- **동기 프로젝션 선택 이유**: `SessionProjector`가 `@EventListener` + `Propagation.MANDATORY`로 이벤트 저장과 같은 트랜잭션 안에서 세션을 갱신한다. 훅 응답이 돌아온 직후 웹에서 조회해도 최신 세션 상태가 즉시 보인다.
- **동시성·멱등성 처리**:
  - 이벤트는 `(member_id, client_event_id)` 유니크 제약으로 outbox 재전송 시 중복 저장을 막는다.
  - 세션 생성은 `INSERT ... ON CONFLICT (member_id, session_id) DO NOTHING` 후 `PESSIMISTIC_WRITE` 잠금으로 동시 훅 경쟁을 막는다.
  - 바뀐 파일은 `SessionStart`와 `Stop`·`SessionEnd` 사이의 git 상태(세션 중 커밋 + 미커밋 변경, 시작 전부터 더러웠던 파일 제외)로 계산해 `Stop`·`SessionEnd` 이벤트의 선택 필드 `changedFiles`(`string[]`, 옛 훅·비-git·git 실패 시 생략 가능)로 동기화하며, `changedFiles`가 생략되면 도구 이벤트(`Write`, `Edit`, `MultiEdit`, `NotebookEdit`) 집계를 그대로 쓴다.

### 2.2 인증·권한 모델 (1단계 단순화)
1단계는 별도 로그인 없이 2종류의 Bearer 키로 구분한다.
- **팀 키 (`tai_t_...`)**: 팀 생성 시 1회 발급. 팀원 추가, 개인 키 발급/재발급, 팀 전체 세션 목록/상세(원문 공유를 켠 원문 포함) 조회 가능.
- **개인 키 (`tai_m_...`)**: 팀원별 1회 발급(재발급 시 기존 키 즉시 폐기). 훅 이벤트 전송, 본인 세션 요약 저장, 내 최근 이벤트 확인(`/v1/events/recent`), 팀 세션 조회(원문 공유를 켠 원문 포함).
- 두 키 모두 32자(약 190비트 엔트로피) 무작위 문자열이며 서버 DB에는 SHA-256 해시만 저장한다.

### 2.3 인계 시 확인 및 수정 사항
이전 워커가 작성한 `server/` 뼈대를 `./gradlew build`로 검증한 결과 기본 구조가 스펙과 잘 맞아 그대로 이어가며, 코드 점검 중 발견한 다음 항목을 보완한다.

1. **`SecretMasker.maskAndTruncate` 길이 초과 버그 수정**:
   - 기존 구현은 `masked.substring(0, maxLength) + "…"`로 반환해 `maxLength=1000`일 때 길이가 `1001`이 되어 PostgreSQL `varchar(1000)` 컬럼 삽입 시 오류가 발생할 수 있었다. `maxLength - 1`로 자르고 `"…"`를 붙여 항상 `length <= maxLength`를 보장하도록 수정한다.
2. **`SecretMasker` 긴 토큰 정규식 오탐 수정**:
   - 기존 패턴 `(?<![A-Za-z0-9_\\\\-])[A-Za-z0-9_-]{32,}(?![A-Za-z0-9_-])`은 lookbehind 이스케이프가 잘못되어 있었고, 32자 이상의 일반 Java 클래스명·파일 경로(예: `SessionTestRunRepositoryIntegrationTest.java`)나 UUID까지 `[REDACTED]`로 치환하는 문제가 있었다.
   - 영문자와 숫자가 함께 포함된 32자 이상 토큰만 매칭하고 표준 UUID(`8-4-4-4-12`)는 제외하도록 개선하며, PEM 개인키 블록 마스킹을 추가한다.
3. **PostgreSQL 이미지 버전 고정**:
   - `TestcontainersConfiguration`의 `postgres:latest`를 `compose.yaml`과 동일하게 `postgres:17`로 고정해 개발·테스트 환경 불일치를 없앤다.
4. **로컬 웹 개발 CORS 설정**:
   - Vite 개발 서버(`http://localhost:5173`) 프록시 외에 직접 호출에도 동작하도록 `dev.teamai.common.web.CorsConfig`를 추가한다.

### 2.4 Claude Code 훅 및 백그라운드 요약 설계
- `.claude/settings.json`: 공용 설정 파일(개인 키 없음). `PreToolUse`(`Bash`)에서 `"${CLAUDE_PROJECT_DIR:-.}/.teamai/hooks/block-dangerous-git.sh"`를, `SessionStart`, `UserPromptSubmit`, `PostToolUse`, `PostToolUseFailure`, `Stop`, `SessionEnd`에서 `"${CLAUDE_PROJECT_DIR:-.}/.teamai/hooks/send.sh" <event>`를 호출한다.
- `.teamai/hooks/block-dangerous-git.sh`: `Bash` 도구 실행 전에 `git push`, `git reset --hard`, `git clean -f`/`--force`, `git branch -D`/`-d -f`, `git checkout .`, `git restore .`를 종료 코드 `2`로 차단하되, `git restore --staged .`(작업 트리 미변경 스테이징 해제)과 `git` 하위 명령이 아닌 문자열 인자는 허용한다.
- `.teamai/hooks/lib.py`: macOS·Linux 기본 `python3` 표준 라이브러리만 쓰는 공용 헬퍼. 초기 구현에서 `send.sh` 내 heredoc(`python3 - <<'PY'`)이 macOS 기본 Bash 3.2 파서 및 `stdin` 파이프 점유 충돌을 일으키는 문제를 E2E 검증에서 발견하여, `send.sh`와 `summarize.sh`가 공통으로 호출하는 별도 헬퍼 `lib.py`로 분리했다.
- `.teamai/hooks/send.sh`:
  - `TEAMAI_SUMMARY=1`이면 즉시 `exit 0`으로 종료해 요약용 `claude -p` 세션이 다시 기록되는 무한 루프를 차단한다.
  - 개인 키는 `TEAMAI_KEY` 환경 변수 또는 gitignore된 `.teamai/key`에서 읽는다. 키가 없으면 조용히 종료한다.
  - macOS·Linux 기본 도구(`bash`, `curl`, `python3` 표준 라이브러리)만 사용한다.
  - `UserPromptSubmit`의 `prompt`는 `.teamai/local.json`에 `"sharePrompts": true`가 명시된 경우에만 전송한다.
  - 전송 전 클라이언트 측에서 서버 `SecretMasker`와 동일한 패턴으로 비밀 문자열을 `[REDACTED]`로 마스킹한다.
  - `curl -m 3`으로 `POST /v1/events`에 전송하고, 서버 미응답·네트워크 오류·5xx 시 `.teamai/outbox.jsonl`에 적재한다. 다음 훅 실행 시 락 디렉터리(`.teamai/.outbox.lock`)로 동시 실행을 직렬화해 `POST /v1/events/batch`로 밀린 이벤트를 먼저 재전송한다.
- `.teamai/hooks/summarize.sh`:
  - `Stop` 또는 `SessionEnd`에서 `.teamai/local.json`의 `"summary"`가 `false`가 아니고 `transcript_path` 파일이 존재하면 백그라운드로 실행한다.
  - `TEAMAI_SUMMARY=1`을 설정하고 비밀 마스킹된 대화 기록 요약 프롬프트를 `claude -p`에 전달해 한국어 요약을 만든 뒤 `POST /v1/sessions/{sessionId}/summary`로 보낸다.

### 2.5 웹 UI 설계 (`web/`)
- Node 20.12.1 호환을 위해 Vite 6.4.6 + React 19.3.1 + TypeScript 5.8.3 + Vitest 3.2.7을 사용한다(시스템 전역 설치 없음).
- 한국어 UI로 다음 화면을 제공한다:
  1. 접속/시작 화면 (팀 만들기 + 팀 키/개인 키 입력 + "무엇이 기록되고 무엇이 공유되는지" 안내)
  2. 팀·키 관리 화면 (팀원 추가, 개인 키 발급/재발급, `.teamai/key` 설정 방법 및 프라이버시 안내를 한 화면에 표시)
  3. 기록 연결 확인 화면 (`GET /v1/events/recent`로 내 키의 최근 이벤트 확인)
  4. 팀 기록 화면 (팀원별 필터, 세션 타임라인 카드, 세션 상세: 요약·바뀐 파일·테스트 결과·이벤트 타임라인, 원문 공유를 켠 원문 표시)

## 3. 구현 및 완료 조건 체크리스트

### 완료 조건 1: 서버 빌드 및 자동 테스트 (`./gradlew build`)
- [x] 기존 서버 뼈대 `./gradlew build` 통과 확인 및 초기 커밋
- [x] `SecretMasker` 수정, `CorsConfig`, `TestcontainersConfiguration`(`postgres:17`), `compose.yaml` 반영
- [x] `ArchitectureTest` 작성 (`ApplicationModules.of(...).verify()` + ArchUnit 계층·모듈 경계 규칙)
- [x] `SecretMaskerTest` 단위 테스트 작성
- [x] `TeamAiIntegrationTest` 작성 (Testcontainers PostgreSQL + 팀/키/이벤트/배치 중복 제거/세션 집계/요약/프롬프트 본인 전용 조회)
- [x] `./gradlew build` 전체 통과 확인 (15/15 통과)

### 완료 조건 2: 웹 빌드 및 테스트 (`web/`)
- [x] Node 20.12 호환 Vite 6 + React + TypeScript 프로젝트 구성
- [x] 팀 만들기·팀원 추가·키 발급 및 `.teamai/key` 안내 + 기록·공유 안내 구현
- [x] 기록 연결 확인 화면 구현 (`/v1/events/recent`)
- [x] 팀 기록 화면(세션 타임라인·필터·세션 상세) 구현
- [x] 웹 테스트(Vitest) 작성 및 `npm test`(4/4 통과), `npm run build` 통과 확인

### 완료 조건 3: 끝에서 끝까지(E2E) 검증
- [x] `.claude/settings.json`, `.teamai/hooks/send.sh`, `.teamai/hooks/summarize.sh`, `.teamai/hooks/lib.py` 작성
- [x] 로컬 PostgreSQL(`docker compose up -d`) + Spring Boot 서버 + Vite 웹 기동
- [x] 팀·팀원 생성 및 개인 키 발급
- [x] Claude Code 훅 형식 샘플 JSON을 `send.sh`에 파이프 입력 (`SessionStart` → `UserPromptSubmit` → `PostToolUse` → `Stop`)
- [x] API 및 실제 렌더링된 웹 화면(Orca 헤드리스 브라우저, 콘솔 오류 0건)에서 세션·이벤트 표시 확인
- [x] 서버 중단 상태에서 `send.sh` 실행(차단 없이 exit 0) → `.teamai/outbox.jsonl` 2건 적재 → 서버 재기동 후 `SessionEnd` 훅에서 일괄 재전송 및 outbox 비워짐 확인

### 완료 조건 4: 기본 설정 원문 비저장 확인
- [x] 통합 테스트 및 E2E PostgreSQL 직접 조회에서 `sharePrompts` 미설정 시 `prompt`가 전부 `NULL`임을 검증
- [x] `sharePrompts: true`(원문 공유) 옵트인 시 마스킹 저장 및 같은 팀(팀원·팀 키) 조회 허용, 다른 팀 차단 검증

### 완료 조건 5: 문서 및 프로젝트 기준
- [x] `.teamai/standards.md` 작성 및 `CLAUDE.md` 연결
- [x] `.gitignore`에 `.teamai/key`, `.teamai/local.json`, `.teamai/outbox.jsonl` 추가
- [x] `README.md` 작성 (실행 방법, 팀원 연결 방법, 훅 전송 데이터 목록, 보안 모델, 알려진 한계)

### 완료 조건 6: 최종 보고 및 정리
- [x] 모든 테스트·빌드 재확인 및 깨끗한 `git status` 확인
- [x] 체크리스트 최종 갱신 및 완료 보고 (`worker_done`)
