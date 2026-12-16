export type SummaryFrequency = 'every' | 'reduced' | 'minimal';

/** 활동 시각 공개 단위: 다른 팀원·팀 키에 내 세션 시각을 이 단위로 묶어 보여 준다(본인은 항상 분 단위). */
export type ActivityUnit = 'minute' | '30m' | '1h' | '2h' | '3h';

export type AgentType = 'claude-code' | 'codex' | 'antigravity' | 'none';

/** 승인 대기 중인 공용 규칙 변경 하나 */
export interface PendingRuleChange {
  versionId: string;
  path: string;
  versionNo: number;
  memberName: string | null;
  occurredAt: string;
  /** 옛 서버 응답에는 없을 수 있다 */
  status?: RuleVersion['status'];
  findings?: RuleFinding[];
  suspicious?: boolean;
}

/** 숨은 지시 의심 하나. 보이지 않는 문자는 발췌에 ⟨U+200B⟩처럼 드러나 있다. */
export interface RuleFinding {
  line: number;
  kind: 'invisible' | 'comment' | 'override' | 'exfiltration' | 'concealment' | 'base64';
  excerpt: string;
}

export interface RuleFileSummary {
  path: string;
  latestVersion: number;
  pendingCount: number;
  lastChangedAt: string;
  lastChangedBy: string | null;
}

export interface RulesOverview {
  pending: PendingRuleChange[];
  files: RuleFileSummary[];
}

export interface RuleDiffLine {
  kind: 'same' | 'add' | 'del';
  text: string;
}

export interface RuleVersion {
  id: string;
  path: string;
  versionNo: number;
  /** 기준 · 승인 대기 · 승인됨(새 기준) · 대체됨(더 새 버전이 승인됨) */
  status: 'BASELINE' | 'PENDING' | 'APPROVED' | 'SUPERSEDED';
  hash: string;
  memberId: string | null;
  memberName: string | null;
  occurredAt: string;
  truncated: boolean;
  content: string;
  diff: RuleDiffLine[];
  approvedByName: string | null;
  approvedAt: string | null;
  findings?: RuleFinding[];
}

export interface RuleApproval {
  versionId: string;
  status: 'APPROVED';
  approvedByName: string;
  approvedAt: string;
  supersededCount: number;
}

export interface TeamInfo {
  id: string;
  name: string;
  createdAt: string;
}

export interface TeamCreated extends TeamInfo {
  teamKey: string;
}

/** 내 설정의 AI별 작업 모델·노력치. null이면 그 칸은 내 기본값을 따른다(team-ai가 아무것도 쓰지 않음). */
export interface AgentModels {
  claudeCode: string | null;
  claudeCodeEffort: string | null;
  codex: string | null;
  codexEffort: string | null;
  antigravity: string | null;
  /** 요약 횟수: every(답변이 끝날 때마다, 기본) · reduced(줄이기) · minimal(최소). 옛 서버는 보내지 않는다. 저장할 때 비우면 서버가 지금 값을 둔다. */
  summaryFrequency?: SummaryFrequency | null;
  /** 활동 시각 공개 단위. 옛 서버는 보내지 않는다. 저장할 때 비우면 서버가 지금 값을 둔다. */
  activityUnit?: ActivityUnit | null;
  /** 내 GitHub 아이디. 계획판의 "내 담당 이슈 모두 가져오기"가 쓴다. 옛 서버는 보내지 않는다. 저장할 때 비우면 서버가 지금 값을 둔다. */
  githubLogin?: string | null;
}

/** GitHub 이슈 한꺼번에 가져오기 결과: 새로 만든 카드 수와 이미 카드가 있어 건너뛴 이슈 수. */
export interface GitHubImportResult {
  created: number;
  existing: number;
}

export interface ModelOption {
  value: string;
  label: string;
}

/** 서버 고정 목록(GET /api/agent-model-options). Codex 모델마다 받는 노력치가 다르다. */
export interface AgentModelCatalog {
  claudeCodeModels: ModelOption[];
  claudeCodeEfforts: ModelOption[];
  codexModels: (ModelOption & { efforts: string[] })[];
  codexEfforts: ModelOption[];
  antigravityModels: ModelOption[];
}

export interface MemberInfo {
  id: string;
  teamId: string;
  name: string;
  agent: string;
  createdAt: string;
  keyPrefix: string | null;
  keyIssuedAt: string | null;
  /** 알림에서 @로 부를 디스코드 아이디. 팀 키와 본인에게만 보인다. */
  discordUserId?: string | null;
  /** 내보낸 때. 있으면 '나간 팀원'이다. */
  removedAt?: string | null;
  /** 훅이 마지막으로 알려 준 키트 버전(옛 키트면 null). */
  kitVersion?: string | null;
  kitSeenAt?: string | null;
  /** 서버가 아는 최신 키트보다 낮으면 true('키트 갱신 필요'). */
  kitOutdated?: boolean;
  /** 웹 내 설정에 넣은 GitHub 아이디. GitHub 이슈 카드의 담당자를 팀원과 잇는다. 옛 서버는 보내지 않는다. */
  githubLogin?: string | null;
}

/** 감사 기록 종류(서버 `AuditLog.Action`과 같은 이름). */
export type AuditAction =
  | 'KEY_ISSUED'
  | 'KEY_REISSUED'
  | 'KEY_REVOKED'
  | 'KEY_FILE_DOWNLOADED'
  | 'TEAM_KEY_REISSUED'
  | 'MEMBER_ADDED'
  | 'MEMBER_REMOVED'
  | 'MEMBER_AGENT_CHANGED'
  | 'INTEGRATION_KEY_ISSUED'
  | 'INTEGRATION_KEY_REVOKED'
  | 'INGEST_KEY_ISSUED'
  | 'INGEST_KEY_REVOKED'
  | 'OBSERVABILITY_CHANGED'
  | 'RULE_APPROVED'
  | 'SHARE_PROMPTS_CHANGED'
  | 'LOGIN_LOCKED'
  | 'TEAM_EXPORTED'
  | 'TEAM_DELETION_SCHEDULED'
  | 'TEAM_RESTORED'
  | 'PROMPT_RETENTION_CHANGED'
  | 'CARD_DELETED'
  | 'SUMMARY_EDITED';

/** 감사 기록 한 줄(키 값 없음). */
export interface AuditEntry {
  id: string;
  at: string;
  actorKind: 'TEAM' | 'MEMBER' | 'SYSTEM';
  actorName: string | null;
  action: AuditAction;
  target: string | null;
  detail: string | null;
  ipPrefix: string | null;
}

/** 팀 데이터 보관 정책. */
export interface DataPolicy {
  /** 원문 보존 기간(30·90·180일), null이면 무기한. */
  promptRetentionDays: number | null;
  deletionScheduledAt: string | null;
  deleteAfter: string | null;
}

export interface IssuedKey {
  memberId: string;
  memberName: string;
  key: string;
  issuedAt: string;
}

export interface MeResponse {
  kind: 'TEAM' | 'MEMBER';
  team: TeamInfo;
  member: MemberInfo | null;
  /** 서버가 아는 최신 키트 버전. */
  latestKitVersion?: string | null;
}

export interface EventView {
  id: string;
  memberId: string;
  sessionId: string;
  event: string;
  agent: string;
  occurredAt: string;
  receivedAt: string;
  toolName: string | null;
  filePath: string | null;
  testCommand: string | null;
  testResult: 'passed' | 'failed' | null;
  detail: string | null;
  prompt: string | null;
}

export interface SessionItem {
  id: string;
  sessionId: string;
  memberId: string;
  memberName: string;
  agent: string;
  startedAt: string;
  endedAt: string | null;
  closed: boolean;
  lastEventAt: string;
  promptCount: number;
  toolCount: number;
  testsPassed: number;
  testsFailed: number;
  lastTestResult: 'passed' | 'failed' | null;
  summary: string | null;
  summaryAt: string | null;
  changedFiles: string[];
  /** 정해진 칸 요약. 옛 자유 문장 요약만 있으면 null. 옛 서버 응답에는 없다. */
  structured?: StructuredSummary | null;
  cardId?: string | null;
  durationSeconds?: number;
  /** 있으면 AI 세션이 아니라 팀원이 직접 한 커밋('직접 작업'). 옛 서버 응답에는 없다. */
  commit?: HumanCommit | null;
}

/** 직접 작업 커밋: 짧은 해시, 커밋 메시지 첫 줄, 브랜치. */
export interface HumanCommit {
  hash: string;
  message: string | null;
  branch: string | null;
}

export type SummaryStatus = 'done' | 'in_progress' | 'blocked';

/** AI가 쓰는 정해진 칸. 쓸 내용이 없는 칸은 빈 목록이거나 null이다. */
export interface StructuredSummary {
  headline: string | null;
  status: SummaryStatus | null;
  done: string[];
  decisions: string[];
  headsUp: string[];
  remaining: string[];
}

export interface FileChange {
  path: string;
  changeCount: number;
  lastChangedAt: string;
}

export interface TestRun {
  command: string;
  result: 'passed' | 'failed';
  occurredAt: string;
}

export interface SessionDetail {
  session: SessionItem;
  owner: boolean;
  files: FileChange[];
  testRuns: TestRun[];
  /** 본인 세션이면 이벤트 전부, 아니면 원문 공유를 켜고 보낸 프롬프트 이벤트만(이벤트 타임라인은 본인만 본다). */
  events: EventView[];
  /** 세션 주인이 활동 시각 공개 단위를 골라 묶어 보는 중이면 그 길이(분), 아니면 0. 옛 서버 응답에는 없다. */
  timeUnitMinutes?: number;
  /** 다른 팀원·팀 키에 보이는 시각 없는 작업 흐름(본인 세션이거나 대화가 없으면 null). 옛 서버 응답에는 없다. */
  workFlow?: WorkFlow | null;
}

/** 대화(질문 하나와 그 답) 단위 작업 흐름. 시각·질문 내용·도구 이름은 없다. */
export interface WorkFlow {
  turns: { filesChanged: number; testRuns: number; testsFailed: number }[];
}

export type CardStatusApi = 'TODO' | 'IN_PROGRESS' | 'IN_REVIEW' | 'DONE';

export interface CardAgentSession {
  id: string;
  sessionId: string;
  /** 세션 주인(내 요약인지 판단). 옛 서버는 보내지 않는다. */
  memberId?: string | null;
  memberName: string;
  agent: string;
  active: boolean;
  summary: string | null;
  lastEventAt: string;
  structured?: StructuredSummary | null;
  changedFileCount?: number;
  testsPassed?: number;
  testsFailed?: number;
  durationSeconds?: number;
  commit?: HumanCommit | null;
}

export interface CardAssignee {
  memberId: string;
  name: string;
  agent: string;
  session: CardAgentSession | null;
}

export interface CardOverlap {
  detectedAt: string;
  withMemberId: string;
  withMemberName: string;
  /** 상대 세션이 카드와 연결되지 않았으면 null */
  withCardId: string | null;
  withCardTitle: string | null;
  files: string[];
  /** 상대가 AI 세션이 아니라 직접 작업(로컬 git 훅 기록)이면 true. 옛 서버 응답에는 없다. */
  humanWork?: boolean;
}

/** 카드 활동 기록 하나: 겹침 경고 뒤 계속 고침(OVERLAP_CONTINUED) 또는 담당자 변경(ASSIGNEE_CHANGED). */
export interface CardActivity {
  occurredAt: string;
  kind: string;
  memberId: string | null;
  /** 계속하기를 고르거나 담당자를 바꾼 팀원. 팀 키로 바꿨으면 null */
  memberName: string | null;
  withCardId: string | null;
  withCardTitle: string | null;
  withMemberName: string | null;
  filePath: string | null;
  fromMemberName?: string | null;
  toMemberName?: string | null;
}

export interface CardHandoffSession {
  sessionId: string;
  memberName: string;
  summary: string | null;
  lastEventAt: string;
  changedFiles: string[];
  structured?: StructuredSummary | null;
  commit?: HumanCommit | null;
}

/** 이전 담당자에게서 이어받을 내용. 서버가 이미 저장된 요약·기록만 모은다. */
export interface CardHandoff {
  /** 남은 일(카드 설명) */
  remaining: string | null;
  sessions: CardHandoffSession[];
  changedFiles: string[];
  truncatedFiles: number;
  overlaps: CardOverlap[];
  activities: CardActivity[];
}

export interface GitHubIssue {
  repositoryId: number;
  id: number;
  number: number;
  title: string;
  state: 'open' | 'closed';
  assignees: string[];
  url: string;
  updatedAt: string;
}

export interface RecordStatus {
  memberId: string;
  diagnosticAt: string | null;
  gitAt: string | null;
  intellijAt: string | null;
  aiAt: string | null;
  unknownAt: string | null;
}

export interface GitHubIssueSettings {
  repository: string | null;
  newIssueUrl: string | null;
  ready: boolean;
}

export interface WorkCard {
  githubIssue?: GitHubIssue | null;
  /** 카드를 만든 팀원(개인 키로 만들었을 때). 그 팀원만 개인 키로 지운다. 없으면 팀 키로만 지운다. 옛 서버는 보내지 않는다. */
  createdBy?: string | null;
  id: string;
  teamId: string;
  /** 팀마다 1부터 늘어나는 짧은 카드 번호. 브랜치 이름 card-12-login으로 PR과 카드를 잇는다. */
  number?: number;
  title: string;
  description: string | null;
  status: CardStatusApi;
  assignee: CardAssignee | null;
  dueDate: string | null;
  fileScope: string[];
  sessions: CardAgentSession[];
  /** 다른 팀원 작업과의 겹침 기록(최근순). 옛 서버 응답에는 없을 수 있다. */
  overlaps?: CardOverlap[];
  /** 카드 활동 기록(최근순). 옛 서버 응답에는 없을 수 있다. */
  activities?: CardActivity[];
  /** 이전 담당자 세션이 없으면 null. 옛 서버 응답에는 없을 수 있다. */
  handoff?: CardHandoff | null;
  /** 연결된 세션의 마지막 아키텍처 검사 결과. 검사한 적 없거나 옛 서버 응답이면 없다. */
  archCheck?: ArchCheckResult | null;
  createdAt: string;
  updatedAt: string;
}

export interface ArchCheckResult {
  result: 'passed' | 'failed' | 'timeout';
  /** 어긴 규칙과 파일의 짧은 요약(가려져 있음). */
  summary: string | null;
  durationMs: number;
  checkedAt: string;
  /** 실패 종류. 'n-plus-one'이면 쿼리 수 상한 초과(N+1 의심). */
  kind?: 'n-plus-one' | null;
}

/** 지금 작업 중 보기: AI 세션, 직접 작업(사람 작업), 진행 중 카드의 예정 범위만 있는 경우. */
export type WorkKind = 'AI_SESSION' | 'HUMAN_WORK' | 'CARD_SCOPE';

export interface WorkCardRef {
  id: string;
  number: number;
  title: string;
}

export interface WorkFileItem {
  path: string;
  /** 카드의 예정 범위(실제로 바뀐 파일이 아님) */
  planned: boolean;
  overlap: boolean;
}

export interface WorkingNowEntry {
  memberId: string;
  memberName: string;
  kind: WorkKind;
  agent: string | null;
  card: WorkCardRef | null;
  files: WorkFileItem[];
  lastActiveAt: string;
}

export interface WorkingNowWorker {
  memberId: string;
  memberName: string;
  kind: WorkKind;
  agent: string | null;
  card: WorkCardRef | null;
  planned: boolean;
  lastActiveAt: string;
}

export interface WorkingNowFileRow {
  path: string;
  planned: boolean;
  overlap: boolean;
  workers: WorkingNowWorker[];
}

export interface WorkingNow {
  entries: WorkingNowEntry[];
  files: WorkingNowFileRow[];
  lookup: { path: string; workers: WorkingNowWorker[] } | null;
}

export interface NewWorkCard {
  title: string;
  description?: string | null;
  assigneeId: string | null;
  dueDate: string | null;
  fileScope: string[];
}

/** 매일 진행 요약(디스코드 웹훅) 설정. 웹훅 주소는 끝 4글자(webhookHint)만 돌아온다. */
export interface DigestSetting {
  configured: boolean;
  webhookHint: string | null;
  sendHour: number;
  enabled: boolean;
  timeZone: string;
}

/** 실시간 알림 종류별 켜짐(겹침·규칙 승인 요청·검사 실패). 웹훅은 매일 요약과 같은 주소를 쓴다. */
export interface AlertSetting {
  overlap: boolean;
  rules: boolean;
  check: boolean;
  /** 카드 댓글의 @이름 부르기. 옛 서버 응답에는 없다. */
  mention?: boolean;
  webhookConfigured: boolean;
}

/** 카드 대화의 팀원 댓글. mine이면 고치기·지우기를 보인다. */
export interface CardComment {
  id: string;
  memberId: string;
  memberName: string;
  body: string;
  createdAt: string;
  editedAt: string | null;
  mine: boolean;
  mentions: string[];
}

export type CardThreadKind =
  | 'SESSION'
  | 'COMMIT'
  | 'OVERLAP'
  | 'ARCH_CHECK'
  | 'ASSIGNEE_CHANGED'
  | 'STATUS_CHANGED'
  | 'OVERLAP_CONTINUED'
  | 'COMMENT'
  | 'REVIEW';

export type ReviewState = 'APPROVED' | 'CHANGES_REQUESTED' | 'COMMENTED';

/** GitHub PR 리뷰(팀원 또는 봇). */
export interface CardReview {
  prNumber: number;
  prUrl: string | null;
  author: string;
  bot: boolean;
  state: ReviewState;
  body: string | null;
  submittedAt: string;
  comments: { path: string | null; line: number | null; body: string; createdAt: string }[];
}

/** 연동 키(GitHub Action용) 상태. `key`는 발급 응답에서만 온다. */
export interface IntegrationKey {
  active: boolean;
  keyPrefix: string | null;
  issuedAt: string | null;
  key: string | null;
}

export interface CardThreadItem {
  kind: CardThreadKind;
  at: string;
  memberName: string | null;
  session: CardAgentSession | null;
  overlap: CardOverlap | null;
  archCheck: { result: string; kind: string | null; sessionId: string } | null;
  activity: CardActivity | null;
  statusMove: { from: CardStatusApi; to: CardStatusApi } | null;
  comment: CardComment | null;
  review?: CardReview | null;
}

/** 카드 대화: 자동 항목과 댓글을 시간순(오래된 것 먼저)으로. */
export interface CardThread {
  cardId: string;
  cardNumber: number;
  items: CardThreadItem[];
}

export interface DigestSettingInput {
  webhookUrl?: string;
  sendHour: number;
  enabled: boolean;
}
export interface ObservabilitySettings {
  mode: 'OFF' | 'BASIC' | 'EXTERNAL';
  provider?: 'GRAFANA' | 'DATADOG' | null;
  dashboardUrl?: string | null;
}

export interface ObservabilityView {
  enabled: boolean;
  settings: ObservabilitySettings;
  keyActive: boolean;
  points: {
    startSecond: number;
    requests: number;
    errors: number;
    p95Millis: number | null;
    p95Overflow: boolean;
  }[];
}

/** 홈(오늘) 화면 묶음 응답(`GET /api/teams/{teamId}/home`). */
export interface HomeView {
  viewer: { kind: 'TEAM' | 'MEMBER'; memberId: string | null; memberName: string | null };
  memberCount: number;
  workingCount: number;
  people: HomePerson[];
  overlaps: HomeOverlapLine[];
  inbox: HomeInboxItem[];
  myCards: HomeMyCard[];
  records: HomeRecordRow[];
}

export interface HomePerson {
  memberId: string;
  name: string;
  working: boolean;
  kind: WorkKind | null;
  agent: string | null;
  /** 직접 작업의 출처: IntelliJ 편집 중(ide) 또는 git 훅(git) */
  source: 'ide' | 'git' | null;
  card: WorkCardRef | null;
  file: string | null;
  filePlanned: boolean;
  fileCount: number;
  overlap: boolean;
  lastActiveAt: string | null;
  /** 키트가 최신보다 낮으면 true('키트 갱신 필요'). */
  kitOutdated?: boolean;
}

export interface HomeOverlapLine {
  path: string;
  planned: boolean;
  /** 내 작업도 이 파일을 건드리면 true */
  mine: boolean;
  workers: WorkingNowWorker[];
}

export type HomeInboxKind = 'MENTION' | 'RULE_APPROVAL' | 'HANDOFF';

export interface HomeInboxItem {
  kind: HomeInboxKind;
  key: string | null;
  at: string;
  fromName: string | null;
  card: WorkCardRef | null;
  text: string;
  versionId: string | null;
  versionNo: number;
  suspicious: boolean;
  remainingCount: number;
}

export interface ReviewTodo {
  kind: 'CHANGES_REQUESTED' | 'LINE';
  prNumber: number | null;
  author: string;
  bot: boolean;
  path: string | null;
  line: number | null;
  body: string;
  at: string;
}

export interface ContextComment {
  memberName: string;
  createdAt: string;
  body: string;
}

export interface HomeMyCard {
  id: string;
  number: number;
  title: string;
  status: CardStatusApi;
  overlap: boolean;
  lastSession: {
    text: string | null;
    memberName: string;
    agent: string;
    human: boolean;
    active: boolean;
    at: string;
  } | null;
  /** 다음 AI 세션 시작 문맥에 들어가는 것(카드 문맥과 같은 데이터) */
  next: {
    reviewTodos: ReviewTodo[];
    comments: ContextComment[];
    handoff: CardHandoff | null;
    overlaps: { path: string; withMemberName: string; withKind: WorkKind }[];
  };
}

export interface HomeRecordRow {
  session: SessionItem & { archCheck?: ArchCheckResult | null };
  card: WorkCardRef | null;
}

/** 요약 한 벌(자유 문장과 정해진 칸). */
export interface SummarySnapshot {
  summary: string | null;
  structured: StructuredSummary | null;
}

/** 요약을 고친 기록 한 줄. before는 처음 쓴 요약이면 null. */
export interface SummaryEdit {
  id: string;
  editedAt: string;
  memberId: string;
  memberName: string;
  before: SummarySnapshot | null;
  after: SummarySnapshot;
}
