# team-ai

학생 팀(3~6명)이 한 저장소에서 각자 코딩 에이전트로 작업한 기록을 모아 공유하고, 계획과 리뷰를 함께 맞추기 위한 협업 도메인이다.

## Language

### 팀과 인증

**팀** (`Team`, `team`):
한 저장소를 함께 쓰는 학생 3~6명의 프로젝트 단위.
_Avoid_: 조직, 워크스페이스, 그룹, 방

**팀원** (`Member`, `member`, `MemberInfo`):
팀에 속해 자신의 코딩 에이전트로 작업하는 개별 학생.
_Avoid_: 사용자, 유저, 계정, 개발자

**팀 키** (`TeamInfo.Created.teamKey`, `Caller.Kind.TEAM`):
팀을 만들 때 한 번 발급되어 팀원 추가와 개인 키 발급에 쓰는 팀 관리용 키.
_Avoid_: 관리자 비밀번호, 마스터 키, 어드민 토큰

**개인 키** (코드 이름: `MemberKey`, `member_key`, `.teamai/key`):
팀원마다 발급되는 키로, 훅이 서버에 이벤트를 보낼 때와 기록을 조회할 때 쓴다.
(포크 추가) 원본은 이 키를 "기록 키"로 부른다. 실제로 써 보니 웹에 로그인할 때 넣는 키가 "기록 키"라는 이름만으로는 내 키라는 것이 잘 드러나지 않아, 이 포크에서는 "개인 키"로 부른다. 옛 DB 마이그레이션 주석의 "기록 키"는 같은 뜻이다(적용된 마이그레이션은 고치지 않는다).
_Avoid_: 기록 키, 팀원 키, 멤버 키, API 키, 액세스 토큰

**수집 전용 키** (`tai_o_…`):
팀 앱의 기본 지표 30초 구간을 보내는 전용 키. 팀 키로 발급하거나 폐기한다.

**팀 관측** (`observability`):
팀 앱의 기본 지표를 받거나 팀원이 자체 대시보드 링크를 볼 수 있게 하는 기능.

### 기록 수집과 프라이버시

**훅** (`.claude/settings.json`, `.teamai/hooks/`):
에이전트가 세션 시작, 도구 실행 전후, 종료 같은 정해진 시점에 자동으로 실행하는 명령.
_Avoid_: 플러그인, 익스텐션, 웹훅, 콜백, 데몬

**이벤트** (코드 이름: `AgentEvent`, `agent_event`, `IncomingEvent`, `EventView` — 훅·JSON `eventId` ↔ DB `client_event_id`·`clientEventId`, 훅·JSON `event` ↔ DB `event_type`·`eventType`):
훅이 서버로 보낸 하나의 작업 기록.
_Avoid_: 로그, 액션, 텔레메트리, 핑

**세션** (코드 이름: `AgentSession`, `agent_session`, `SessionViews` — 서버 세션 기본 키 `id`·`sessionPk`·REST `/api/sessions/{id}` ↔ 에이전트 세션 식별자 `sessionId`):
팀원이 코딩 에이전트를 한 번 켜서 끄기까지의 작업 묶음.
_Avoid_: 스레드, 대화방, 런(run), 작업 기록

**세션 요약** (`AgentSession.summary`, `agent_session.summary`):
세션이 끝날 때 팀원 본인의 에이전트가 만든 짧은 한국어 요약.
_Avoid_: AI 리포트, 회고록, 커밋 요약, 자동 일지

**원문** (코드 이름: `AgentEvent.prompt`, `agent_event.prompt`, `IncomingEvent.prompt`, `EventView.prompt`):
팀원이 AI에게 보낸 프롬프트 그대로(AI의 답은 포함하지 않음).
_Avoid_: 프롬프트 원문, 전문, 로우 데이터, 원본 로그, 채팅 내역

**원문 공유** (코드 이름: `.teamai/local.json`의 `sharePrompts`):
원문을 서버로 보내 팀이 볼 수 있게 팀원이 고른 상태.
_Avoid_: 원문 전송, 프롬프트 공개, 전체 공유, 로깅 허용, 감시 모드

**아웃박스** (`.teamai/outbox.jsonl`):
서버로 못 보낸 이벤트를 임시로 쌓아 두는 로컬 파일.
_Avoid_: 로컬 큐, 임시 버퍼, 실패 로그, 데드레터 큐(DLQ), 오프라인 캐시

### 저장소 기준과 규칙

**프로젝트 기준** (`.teamai/standards.md`):
팀이 정한 아키텍처, 모듈 경계, 언어·프레임워크 버전, 보안 기준 문서.
_Avoid_: 코딩 컨벤션, 스타일 가이드, 환경 설정

**공용 규칙** (`AGENTS.md`, `CLAUDE.md`, `docs/agents/`):
모든 팀원의 AI가 작업 전에 읽고 따르는 저장소 공통 팀 규칙.
_Avoid_: 시스템 프롬프트, 개인 프롬프트, 로컬 설정

### 계획과 리뷰 (다음 단계 포함)

**작업 카드** (`docs/tickets/<기능>/NN-<slug>.md`, 2단계 예정):
한 에이전트 세션 안에 끝에서 끝까지 구현·검증할 수 있도록 세로 조각으로 나눈 작업 단위.
_Avoid_: 이슈, 할 일(todo), 백로그 아이템, 서브태스크

**스프린트** (2단계 예정):
팀이 작업 카드를 묶어 목표를 세우고 결과를 돌아보는 정해진 개발 주기.
_Avoid_: 이터레이션, 페이즈, 차수

**대화 흐름** (2단계 예정; 현 코드 `timeline` / `transcript_path`):
한 세션이나 작업 카드 안에서 팀원의 요청, 에이전트의 도구 실행, 검증 결과가 이어진 시간순 맥락.
_Avoid_: 채팅 로그, 히스토리, 트랜스크립트

**교차 리뷰** (`docs/agents/code-review.md`, 2단계 예정):
작성자가 아닌 다른 팀원이나 별도 리뷰 에이전트가 규칙 축과 스펙 축으로 변경분을 검토하는 절차.
_Avoid_: 코드 검사, 상호 평가, LGTM 체크

**한 방향 문 / 양방향 문** (`.github/pull_request_template.md`):
되돌리기 어렵고 비용이 큰 변경·결정(한 방향 문, one-way door)과 쉽게 되돌릴 수 있는 변경·결정(양방향 문, two-way door)의 구분.
_Avoid_: 고위험/저위험, 파괴적 변경/단순 변경, 메이저/마이너
