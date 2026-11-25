export type AgentType = 'claude-code' | 'codex' | 'antigravity';

export interface TeamInfo {
  id: string;
  name: string;
  createdAt: string;
}

export interface TeamCreated extends TeamInfo {
  teamKey: string;
}

export interface MemberInfo {
  id: string;
  teamId: string;
  name: string;
  agent: string;
  createdAt: string;
  keyPrefix: string | null;
  keyIssuedAt: string | null;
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
  events: EventView[];
}

export type CardStatusApi = 'TODO' | 'IN_PROGRESS' | 'IN_REVIEW' | 'DONE';

export interface CardAgentSession {
  id: string;
  sessionId: string;
  memberName: string;
  agent: string;
  active: boolean;
  summary: string | null;
  lastEventAt: string;
}

export interface CardAssignee {
  memberId: string;
  name: string;
  agent: string;
  session: CardAgentSession | null;
}

export interface WorkCard {
  id: string;
  teamId: string;
  title: string;
  description: string | null;
  status: CardStatusApi;
  assignee: CardAssignee | null;
  dueDate: string | null;
  fileScope: string[];
  sessions: CardAgentSession[];
  createdAt: string;
  updatedAt: string;
}

export interface NewWorkCard {
  title: string;
  description?: string | null;
  assigneeId: string | null;
  dueDate: string | null;
  fileScope: string[];
}
