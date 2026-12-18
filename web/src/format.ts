import type { AgentType } from './types';

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '-';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return new Intl.DateTimeFormat('ko-KR', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  }).format(date);
}

export function formatShortTime(iso: string | null | undefined): string {
  if (!iso) return '-';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return new Intl.DateTimeFormat('ko-KR', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(date);
}

const DAY_MS = 24 * 3600 * 1000;
const KST_OFFSET_MS = 9 * 3600 * 1000;

/** 서버가 날짜로 묶어 보낸 시각(한국 시간 자정)인지. 다른 팀원의 활동 시각은 서버가 날짜로 묶어 보낸다. */
export function isDayOnly(iso: string | null | undefined): boolean {
  const at = iso ? new Date(iso).getTime() : NaN;
  return !Number.isNaN(at) && (at + KST_OFFSET_MS) % DAY_MS === 0;
}

/** 활동 시각: 본인 것은 날짜와 시각, 다른 팀원 것은 날짜만. */
export function formatActivityTime(iso: string | null | undefined): string {
  if (!iso || !isDayOnly(iso)) return formatShortTime(iso);
  return formatDay(iso);
}

/** 시각 없이 날짜만(한국 시간). */
export function formatDay(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return new Intl.DateTimeFormat('ko-KR', { month: '2-digit', day: '2-digit', timeZone: 'Asia/Seoul' }).format(date);
}

/** "방금", "12분 전", "3시간 전", "2일 전" */
export function formatRelative(iso: string | null | undefined, now: number = Date.now()): string {
  if (!iso) return '-';
  const at = new Date(iso).getTime();
  if (Number.isNaN(at)) return iso;
  const minutes = Math.floor(Math.max(0, now - at) / 60_000);
  if (minutes < 1) return '방금';
  if (minutes < 60) return `${minutes}분 전`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours}시간 전`;
  return `${Math.floor(hours / 24)}일 전`;
}

const EVENT_LABELS: Record<string, string> = {
  SessionStart: '세션 시작',
  UserPromptSubmit: '프롬프트 제출',
  PostToolUse: '도구 실행',
  PostToolUseFailure: '도구 실패',
  Stop: '응답 완료',
  SessionEnd: '세션 종료',
  SetupCheck: '설정 진단',
  ArchCheck: '아키텍처 검사',
};

export function eventLabel(event: string): string {
  return EVENT_LABELS[event] ?? event;
}

const AGENT_LABELS: Record<string, string> = {
  'claude-code': 'Claude Code',
  codex: 'Codex',
  antigravity: 'Antigravity',
  human: '직접 작업',
  // 팀원 등록의 '없음': AI를 쓰지 않고 IDE·Git으로 직접만 작업한다.
  none: 'AI 안 씀',
};

/** AI를 쓰지 않는 팀원의 에이전트 값(서버 `TeamService.NO_AI`). */
export const NO_AI: AgentType = 'none';

/** 팀원 등록·수정의 에이전트 선택지(값 → 보이는 이름). */
export const AGENT_CHOICES: { value: AgentType; label: string }[] = [
  { value: 'claude-code', label: 'Claude Code' },
  { value: 'codex', label: 'Codex' },
  { value: 'antigravity', label: 'Antigravity' },
  { value: 'none', label: '없음(AI 안 씀, 직접 작업만)' },
];

export function agentLabel(agent: string): string {
  return AGENT_LABELS[agent] ?? agent;
}
