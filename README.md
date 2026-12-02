<div align="center">

<img src="web/public/favicon.png" width="72" alt="team-ai 로고" />

# team-ai

한 저장소를 함께 쓰는 팀의 코딩 에이전트 세션과 직접 작업 기록을 한 서버에 모아 겹침을 막고 맥락을 잇는 협업 서버

[핵심 기능](#왜-만들었는가) · [화면 미리보기](#핵심-화면-미리보기) · [지원 도구](#지원-도구-및-에이전트) · [아키텍처](#아키텍처-및-데이터-흐름) · [설계 결정](#핵심-설계-결정--보안) · [빠른 시작](#빠른-시작) · [문서](#저장소-구조--문서)

<p>
  <img src="https://img.shields.io/badge/Java-25_LTS-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 25 LTS" />
  <img src="https://img.shields.io/badge/Spring_Boot-4.2-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Spring Boot 4.2" />
  <img src="https://img.shields.io/badge/Spring_Modulith-2.2-6DB33F?style=flat-square&logo=spring&logoColor=white" alt="Spring Modulith 2.2" />
  <img src="https://img.shields.io/badge/React-19-20232A?style=flat-square&logo=react&logoColor=61DAFB" alt="React 19" />
  <img src="https://img.shields.io/badge/Tailwind_CSS-4-06B6D4?style=flat-square&logo=tailwindcss&logoColor=white" alt="Tailwind CSS 4" />
  <img src="https://img.shields.io/badge/PostgreSQL-17-4169E1?style=flat-square&logo=postgresql&logoColor=white" alt="PostgreSQL 17" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue.svg?style=flat-square" alt="License: MIT" /></a>
</p>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/design/screenshots/22-home-dark.png" />
  <source media="(prefers-color-scheme: light)" srcset="docs/design/screenshots/22-home-light.png" />
  <img src="docs/design/screenshots/22-home-light.png" alt="team-ai 오늘(홈) 대시보드 — 지금 작업 중, 파일 겹침 알림, 내 카드, 팀 기록" width="100%" />
</picture>

</div>

---

## 왜 만들었는가

팀원들이 각자 **Claude Code**, **Codex**, **Antigravity**, 또는 **IntelliJ**로 같은 저장소를 동시에 고치면 커밋하고 PR을 올리기 전까지는 누가 어느 파일을 건드리는지 알기 어렵습니다. 어떤 AI 세션이 무엇을 시도하다 막혔는지, 공용 규칙(`AGENTS.md`, `.teamai/standards.md`)이 언제 바뀌었는지, PR 리뷰에서 나온 수정 사항이 다음 AI 세션에 전달되는지도 메신저에 흩어지기 쉽습니다.

**team-ai**는 각 팀원의 로컬 훅·IDE 확장·GitHub Actions에서 들어오는 작업 기록을 한 서버에 모아, 팀 전체가 같은 현실을 보고 이어서 작업할 수 있게 합니다.

| 상황 | GitHub만 쓸 때 | team-ai와 함께 쓸 때 |
| --- | --- | --- |
| **동시 파일 수정** | 커밋·PR 이후에야 충돌을 발견 | AI 세션·IntelliJ 편집 중 같은 파일을 건드리면 즉시 겹침 경고 및 디스코드 알림 |
| **작업 맥락 파악** | 커밋 메시지와 PR 본문에 의존 | 세션 요약, 바뀐 파일, 테스트 결과, 아키텍처 검사 결과를 팀 기록으로 자동 집계 |
| **다음 AI 세션 이어가기** | 이전 대화·PR 리뷰를 매번 수동 복사 | 작업 카드 대화, PR 리뷰, 인수인계 요약이 다음 AI 세션 시작 시 자동 주입 |
| **공용 규칙 변경 관리** | 규칙 파일 수정이 조용히 반영됨 | 변경 이력을 추적하고 바꾼 팀원이 아닌 다른 팀원의 교차 승인 후 기준 반영 |
| **AI 미사용 팀원 참여** | AI 기반 작업 흐름에서 소외되기 쉬움 | Git 훅과 IntelliJ 확장으로 직접 작업 기록·겹침 경고·카드 대화에 동일하게 참여 |

> [!NOTE]
> AI 코딩 에이전트를 쓰지 않는 팀원도 Git 훅(`.teamai/githooks`)과 선택 사항인 IntelliJ 확장(`ide/intellij`)만으로 직접 작업 커밋, 편집 중 파일 겹침 알림, 작업 카드 대화에 함께 참여할 수 있습니다.

---

## 핵심 화면 미리보기

<table>
  <tr>
    <td width="50%" align="center">
      <img src="demo/screenshots/10-live-overlap.png" alt="실시간 파일 겹침 알림 화면" width="100%" />
      <br />
      <b>실시간 파일 겹침 알림</b><br />
      <sub>AI 세션과 직접 작업(IntelliJ)이 같은 파일을 건드리면 즉시 겹침 배너와 경고를 띄웁니다.</sub>
    </td>
    <td width="50%" align="center">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/design/screenshots/23-search-dark.png" />
        <source media="(prefers-color-scheme: light)" srcset="docs/design/screenshots/23-search-light.png" />
        <img src="docs/design/screenshots/23-search-light.png" alt="⌘K 통합 기록 검색 화면" width="100%" />
      </picture>
      <br />
      <b>⌘K 통합 기록 검색</b><br />
      <sub>PostgreSQL <code>pg_trgm</code> 기반 부분 일치로 세션·직접 작업·카드·대화·리뷰·원문을 한 번에 찾습니다.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/design/screenshots/16-working-now-files-dark.png" />
        <source media="(prefers-color-scheme: light)" srcset="docs/design/screenshots/16-working-now-light.png" />
        <img src="docs/design/screenshots/16-working-now-light.png" alt="지금 작업 중 파일별 보기 화면" width="100%" />
      </picture>
      <br />
      <b>지금 작업 중 · 파일별 보기</b><br />
      <sub>"이 파일 지금 고쳐도 되나?"를 팀원별·파일별·카드 예정 범위별로 확인합니다.</sub>
    </td>
    <td width="50%" align="center">
      <img src="demo/screenshots/07-rule-review.png" alt="공용 규칙 버전 비교 및 교차 승인 화면" width="100%" />
      <br />
      <b>공용 규칙 교차 승인</b><br />
      <sub><code>AGENTS.md</code>·<code>.teamai/standards.md</code> 변경 diff를 보고 다른 팀원이 승인해야 새 기준이 됩니다.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/design/screenshots/05-plan-board-dark.png" />
        <source media="(prefers-color-scheme: light)" srcset="docs/design/screenshots/05-plan-board-light.png" />
        <img src="docs/design/screenshots/05-plan-board-light.png" alt="계획판 작업 카드 및 파일 범위 화면" width="100%" />
      </picture>
      <br />
      <b>계획판 &amp; 작업 카드</b><br />
      <sub>할 일·진행 중·리뷰 중·완료 상태와 파일 범위, 연결된 AI 세션·직접 작업 커밋을 관리합니다.</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/design/screenshots/23-audit-log-light.png" alt="감사 기록 화면" width="100%" />
      <br />
      <b>감사 기록 &amp; 데이터 관리</b><br />
      <sub>키 발급·원문 공유 변경 이력을 90일간 기록하고, 팀 데이터 zip 내보내기와 30일 유예 삭제를 지원합니다.</sub>
    </td>
  </tr>
</table>

---

## 지원 도구 및 에이전트

| 도구 / 연동 | 설정 위치 | 기록·연동 내용 |
| --- | --- | --- |
| **Claude Code** | [`.claude/settings.json`](.claude/settings.json) | 세션 시작·프롬프트·도구 실행·실패·종료 훅, 위험 `git` 명령 차단, `TEAMAI_CARD` 문맥 주입, `claude -p` 세션 요약, 세션 끝 아키텍처·N+1 검사 |
| **Codex** | [`.codex/hooks.json`](.codex/hooks.json) | 세션·도구·종료 훅, 위험 `git` 명령 차단, `SessionStart` 문맥 주입, `codex exec` 구조화 요약, 세션 끝 아키텍처 검사(`block`) |
| **Antigravity** | [`.agents/hooks.json`](.agents/hooks.json) | `PreInvocation`·도구·Stop 훅, 위험 `git` 명령 차단, `injectSteps` 문맥 주입, `agy -p` 구조화 요약, 세션 끝 검사(`continue`) |
| **IntelliJ IDEA** (2025.3+) | [`ide/intellij/`](ide/intellij/) | **AI 미사용 팀원 포함** — 편집 중인 파일 경로(코드 내용 미전송) 1분 주기 보고, 겹침 상단 배너·상태 표시줄·풍선 알림·프로젝트 트리 표시 |
| **Git 훅** | [`.teamai/githooks/`](.teamai/githooks/) | 커밋·브랜치 이동·pull/merge 시 직접 작업(`HumanWork`) 기록 전송, 기존 `core.hooksPath` 및 `.git/hooks` 보존 |
| **GitHub Actions** | [`templates/github/`](templates/github/) | 연동 키(`tai_i_...`) 기반 PR 요약 코멘트, PR 리뷰 → 카드 대화 및 다음 AI 세션 자동 전달, 아키텍처 검사 워크플로우 |

---

## 아키텍처 및 데이터 흐름

```mermaid
flowchart LR
  subgraph Inputs["입력 경로 (로컬 · IDE · GitHub)"]
    Hooks["에이전트 훅\nClaude Code · Codex · Antigravity\n(.teamai/hooks, Outbox)"]
    IDE["IntelliJ 확장\n(편집 파일 경로 · 겹침 배너)"]
    Git["Git 훅\n(직접 작업 커밋 · 브랜치)"]
    GHA["GitHub Actions\n(PR 요약 · 리뷰 동기화)"]
  end

  subgraph Server["team-ai 서버 (Spring Modulith 2.2 · Java 25)"]
    Ingest["ingest · session\n(수집 · 마스킹 · 세션 집계)"]
    Collab["board · rules · home · search\n(계획판 · 규칙 승인 · 오늘 · 검색)"]
    Ops["alerts · digest · team · teamdata\n(알림 · 요약 · 인증 · 내보내기)"]
  end

  DB[("PostgreSQL 17\nFlyway · pg_trgm")]

  subgraph Outputs["출력 및 협업 흐름"]
    Web["React 19 웹 대시보드\n(오늘 · 계획판 · 팀 기록 · ⌘K)"]
    NextAI["다음 AI 세션 컨텍스트\n(규칙 · 카드 대화 · PR 리뷰 · 인수인계)"]
    Discord["디스코드 알림\n(실시간 겹침·승인·검사 + 매일 요약)"]
  end

  Hooks -->|"POST /v1/events"| Ingest
  IDE -->|"1분 주기 HumanWork"| Ingest
  Git -->|"HumanWork 커밋"| Ingest
  GHA -->|"Bearer tai_i_..."| Ops

  Ingest --> DB
  Collab --> DB
  Ops --> DB

  DB --> Web
  Collab -->|"SessionStart 주입"| NextAI
  Ops -->|"Webhook"| Discord
```

---

## 핵심 설계 결정 & 보안

> [!IMPORTANT]
> **프라이버시 기본값 — 원문 비전송 & 이중 비밀 마스킹**
> AI에게 보낸 프롬프트 원문은 기본으로 서버에 보내지 않습니다(`.teamai/local.json`의 `"sharePrompts": true`를 켠 경우에만 전송). API 키(`sk-`, `ghp_`, `AKIA`, `tai_*` 등)·JWT·`Bearer` 토큰·PEM 개인키·`password=` 패턴은 훅 전송 전과 서버 저장 시 두 번 `[REDACTED]`로 가립니다.

<details>
<summary><b>구현·검증된 주요 설계 결정 보기 (ADR 19건)</b></summary>

| 영역 | 설계 결정 | 관련 문서 |
| --- | --- | --- |
| **모듈 경계** | `dev.teamai.*` 패키지를 Spring Modulith + ArchUnit으로 강제 검증 (`./gradlew build`) | [ADR 0005](docs/adr/0005-spring-modulith-archunit.md) |
| **비차단 훅 & 아웃박스** | 훅은 `curl -m 3`으로 전송하고 항상 종료 코드 `0`을 반환, 서버 미응답 시 `.teamai/outbox.jsonl`에 적재 후 일괄 재전송 | [ADR 0001](docs/adr/0001-hooks-curl-server.md) |
| **로컬 요약 생성** | 서버가 외부 LLM 키를 보유하지 않고 팀원 본인의 에이전트(`claude -p`, `codex exec`, `agy -p`)로 세션 요약 생성 | [ADR 0004](docs/adr/0004-summaries-by-member-agent.md) |
| **인증 및 웹 세션** | 팀 키(`tai_t_`)·기록 키(`tai_m_`)·연동 키(`tai_i_`)·수집 키(`tai_o_`)는 SHA-256 해시만 저장, 웹은 `__Host-teamai_session` httpOnly 쿠키 사용 | [ADR 0006](docs/adr/0006-bearer-keys-without-login.md) · [ADR 0013](docs/adr/0013-web-session-cookie.md) · [ADR 0014](docs/adr/0014-integration-key.md) |
| **통합 검색** | PostgreSQL `pg_trgm` GIN 인덱스로 세션·직접 작업·카드·대화·리뷰·인수인계·원문 부분 일치 검색 | [ADR 0017](docs/adr/0017-record-search-pg-trgm.md) |
| **데이터 보관 & 내보내기** | 원문 보존 기간 설정, 팀 데이터 일괄 zip 내보내기, 30일 유예 기간 후 팀 완전 삭제, AES-256 `gpg` 백업 | [ADR 0018](docs/adr/0018-team-data-export-and-deletion.md) |
| **배포 & 멀티 사이트** | Docker Compose + Caddy 자동 HTTPS(도메인·IP 인증서), 선택적 서브도메인 사이트 마운트 | [ADR 0012](docs/adr/0012-compose-caddy-deploy.md) · [ADR 0019](docs/adr/0019-caddy-optional-sites.md) |

</details>

---

## 빠른 시작

### 사전 요구 사항
- **Docker** (Docker Compose 포함, PostgreSQL 17 및 운영 배포용)
- **JDK** (Gradle toolchain이 **Java 25 LTS**를 자동 선택/설치)
- **Node.js 20.12 이상** (웹 개발·빌드용)
- 로컬 훅 스크립트는 macOS·Linux·Windows Git Bash의 기본 도구(`bash`, `curl`, `python3`)만 사용합니다.

### 1) 로컬 개발 실행

```bash
# 1. PostgreSQL 17 실행 (호스트 포트 5433)
docker compose up -d

# 2. Spring Boot 서버 실행 (http://localhost:8080)
./gradlew :server:bootRun

# 3. React 웹 개발 서버 실행 (http://localhost:5173)
cd web
npm install
npm run dev
```

### 2) 팀 저장소에 키트 설치 및 팀원 연결

```bash
# 팀장: team-ai 저장소 루트에서 대상 팀 저장소로 훅·설정 키트 복사
bash scripts/install-kit.sh <팀_저장소_경로>

# 팀원: 팀 저장소 루트에서 발급받은 키 파일로 연결
bash .teamai/setup.sh --server <서버_주소> --web <웹_주소> --key-file <받은_키_파일>

# 연결 및 훅 상태 진단
bash .teamai/setup.sh --check
```

### 3) 운영 배포 (Docker Compose + Caddy)

```bash
# 원격 서버(SSH 별칭)로 소스·자료실 동기화 및 빌드·기동
TEAMAI_HOST=<도메인_또는_IP> bash deploy/deploy.sh <ssh_별칭>

# 또는 서버 내에서 직접 실행
docker compose -f deploy/compose.prod.yaml up -d --build
```

### 4) 빌드 및 테스트

```bash
# 서버 전체 빌드 (Spring Modulith verify + ArchUnit + Testcontainers 통합 테스트)
./gradlew build

# 웹 테스트 및 프로덕션 빌드
cd web && npm test && npm run build
```

---

## 저장소 구조 & 문서

```text
team-ai/
├── server/          # Spring Boot 4.2 · Spring Modulith 백엔드 (dev.teamai.*)
├── web/             # React 19 · TypeScript · Tailwind CSS 4 · shadcn/ui 프런트엔드
├── .teamai/         # 에이전트·Git 공용 훅, setup.sh, 프로젝트 기준(standards.md)
├── ide/intellij/    # IntelliJ IDEA 2025.3+ 확장 플러그인
├── deploy/          # 운영 Docker Compose, Caddyfile, 배포·백업·헬스체크 스크립트
├── templates/       # GitHub Actions 워크플로우 템플릿 (PR 요약 · 리뷰 동기화)
├── scripts/         # 키트 설치(install-kit.sh), 설명서 PDF 빌드 및 테스트
├── docs/            # 기능 설명서(guide/), 아키텍처 결정 기록(adr/), 화면 캡처
├── examples/        # 아키텍처 검사(layered/modules/jpa) 및 지표 송신 예제
└── perf/            # k6 수집 엔드포인트 스모크 테스트
```

- **사용자 설명서**: [docs/guide/index.md](docs/guide/index.md) · [문제 해결](docs/guide/troubleshooting.md)
- **프로젝트 기준 & 용어집**: [.teamai/standards.md](.teamai/standards.md) · [GLOSSARY.md](GLOSSARY.md)
- **아키텍처 결정 기록(ADR)**: [docs/adr/](docs/adr/) · [GitHub Action 설치 안내](templates/github/README.md)

---

## 라이선스

[MIT License](LICENSE)
