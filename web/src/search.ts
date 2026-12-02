/** 기록 검색(search/01): 응답 모양, 종류·칸 이름, 주소(`?tab=search&q=…`)에 담는 검색 상태. */

export type SearchKind = 'session' | 'commit' | 'prompt' | 'card' | 'comment' | 'review' | 'handoff';

export interface SearchRange {
  start: number;
  end: number;
}

export interface SearchTarget {
  sessionPk: string | null;
  cardId: string | null;
  cardNumber: number | null;
  commitHash: string | null;
  prNumber: number | null;
  prUrl: string | null;
}

export interface SearchHit {
  kind: SearchKind;
  id: string;
  at: string;
  memberId: string | null;
  memberName: string | null;
  memberLeft: boolean;
  /** 리뷰는 GitHub 아이디, 인수인계는 넘겨준 팀원 */
  actor: string | null;
  title: string | null;
  field: string | null;
  snippet: string | null;
  highlights: SearchRange[];
  files: string[];
  fileCount: number;
  target: SearchTarget;
}

export interface SearchResult {
  items: SearchHit[];
  nextCursor: string | null;
}

export const SEARCH_KINDS: readonly { id: SearchKind; label: string }[] = [
  { id: 'session', label: 'AI 세션' },
  { id: 'commit', label: '직접 작업' },
  { id: 'card', label: '카드' },
  { id: 'comment', label: '카드 대화' },
  { id: 'review', label: '리뷰' },
  { id: 'handoff', label: '인수인계' },
  { id: 'prompt', label: '원문' },
];

export function kindLabel(kind: SearchKind): string {
  return SEARCH_KINDS.find((k) => k.id === kind)?.label ?? kind;
}

const FIELD_LABELS: Record<string, string> = {
  headline: '한 줄 요약',
  done: '한 일',
  decisions: '결정과 이유',
  headsUp: '팀원이 알아야 할 것',
  remaining: '남은 일',
  summary: '요약',
  file: '바뀐 파일',
  prompt: '공유된 원문',
  message: '커밋 메시지',
  title: '카드 제목',
  description: '카드 설명',
  comment: '댓글',
  review: '리뷰 의견',
  reviewLine: '줄 의견',
};

export function fieldLabel(field: string | null): string | null {
  return field ? (FIELD_LABELS[field] ?? null) : null;
}

/** 검색 화면 상태. 빈 글자는 '없음'이다. */
export interface SearchState {
  q: string;
  file: string;
  member: string;
  kinds: SearchKind[];
  from: string;
  to: string;
}

export const EMPTY_SEARCH: SearchState = { q: '', file: '', member: '', kinds: [], from: '', to: '' };

export function isEmptySearch(s: SearchState): boolean {
  return !s.q.trim() && !s.file.trim() && !s.member && s.kinds.length === 0 && !s.from && !s.to;
}

/** 주소 쿼리에서 검색 상태를 읽는다. 모르는 종류는 버린다. */
export function readSearchState(search: string): SearchState {
  const p = new URLSearchParams(search);
  const kinds = (p.get('kind') ?? '')
    .split(',')
    .map((k) => k.trim())
    .filter((k): k is SearchKind => SEARCH_KINDS.some((x) => x.id === k));
  return {
    q: p.get('q') ?? '',
    file: p.get('file') ?? '',
    member: p.get('member') ?? '',
    kinds,
    from: p.get('from') ?? '',
    to: p.get('to') ?? '',
  };
}

/** 검색 상태를 API·주소에 쓰는 쿼리로. 빈 칸은 뺀다. */
export function searchParams(s: SearchState): URLSearchParams {
  const p = new URLSearchParams();
  if (s.q.trim()) p.set('q', s.q.trim());
  if (s.file.trim()) p.set('file', s.file.trim());
  if (s.member) p.set('member', s.member);
  if (s.kinds.length) p.set('kind', s.kinds.join(','));
  if (s.from) p.set('from', s.from);
  if (s.to) p.set('to', s.to);
  return p;
}

/** 나눌 수 있는 검색 화면 주소(`?tab=search&…`). */
export function searchHref(s: SearchState): string {
  const p = searchParams(s);
  return `?tab=search${p.toString() ? `&${p.toString()}` : ''}`;
}

/** `days`일 전 날짜(YYYY-MM-DD, 이 브라우저 시간대). */
export function daysAgo(days: number, now: Date = new Date()): string {
  const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() - days);
  const mm = String(d.getMonth() + 1).padStart(2, '0');
  const dd = String(d.getDate()).padStart(2, '0');
  return `${d.getFullYear()}-${mm}-${dd}`;
}

/** 조각을 강조/보통 구간으로 나눈다(겹치거나 범위를 벗어난 위치는 다듬는다). */
export function splitHighlights(text: string, ranges: SearchRange[]): { text: string; mark: boolean }[] {
  const parts: { text: string; mark: boolean }[] = [];
  let at = 0;
  for (const r of [...ranges].sort((a, b) => a.start - b.start)) {
    const start = Math.max(at, Math.min(r.start, text.length));
    const end = Math.max(start, Math.min(r.end, text.length));
    if (start > at) parts.push({ text: text.slice(at, start), mark: false });
    if (end > start) parts.push({ text: text.slice(start, end), mark: true });
    at = end;
  }
  if (at < text.length) parts.push({ text: text.slice(at), mark: false });
  return parts;
}
