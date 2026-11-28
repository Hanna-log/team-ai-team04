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
};

export function agentLabel(agent: string): string {
  return AGENT_LABELS[agent] ?? agent;
}
