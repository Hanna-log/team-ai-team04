import { useCallback, useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import {
  Bot,
  Eye,
  GitCommitHorizontal,
  Handshake,
  KanbanSquare,
  MessageSquare,
  MessageSquareQuote,
  Search,
  X,
} from 'lucide-react';
import { api, ApiError } from '../api';
import { formatShortTime } from '../format';
import {
  EMPTY_SEARCH,
  SEARCH_KINDS,
  daysAgo,
  fieldLabel,
  isEmptySearch,
  kindLabel,
  searchHref,
  searchParams,
  splitHighlights,
  type SearchHit,
  type SearchKind,
  type SearchState,
} from '../search';
import type { MeResponse, MemberInfo } from '../types';
import { Avatar } from './Avatar';
import { EmptyState, ErrorAlert, LeftBadge } from './common';
import { FileChip } from './FileChip';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { cn } from '@/lib/utils';

const KIND_STYLE: Record<SearchKind, { icon: typeof Bot; className: string }> = {
  session: { icon: Bot, className: 'bg-muted text-foreground-2' },
  commit: { icon: GitCommitHorizontal, className: 'bg-signal-context-bg text-signal-context' },
  prompt: { icon: MessageSquareQuote, className: 'bg-status-in-review-bg text-status-in-review' },
  card: { icon: KanbanSquare, className: 'bg-status-in-progress-bg text-status-in-progress' },
  comment: { icon: MessageSquare, className: 'bg-muted text-foreground-2' },
  review: { icon: Eye, className: 'bg-status-in-review-bg text-status-in-review' },
  handoff: { icon: Handshake, className: 'bg-signal-context-bg text-signal-context' },
};

/** 종류 태그: 아이콘 + 글자 + 색. */
export function KindTag({ kind }: { kind: SearchKind }) {
  const style = KIND_STYLE[kind] ?? KIND_STYLE.session;
  const Icon = style.icon;
  return (
    <span className={cn('inline-flex shrink-0 items-center gap-1 rounded-full px-1.5 text-xs leading-5 font-medium', style.className)}>
      <Icon aria-hidden="true" className="size-3" />
      {kindLabel(kind)}
    </span>
  );
}

/** 서버가 준 위치로 일치 부분을 굵게·옅은 강조 색 바탕으로 그린다(HTML을 받지 않는다). */
export function Highlighted({ text, hit }: { text: string; hit: Pick<SearchHit, 'highlights'> }) {
  return (
    <>
      {splitHighlights(text, hit.highlights).map((part, i) =>
        part.mark ? (
          <mark key={i} className="rounded-sm bg-emphasis/15 px-0.5 font-semibold text-foreground">
            {part.text}
          </mark>
        ) : (
          <span key={i}>{part.text}</span>
        ),
      )}
    </>
  );
}

/** 결과 제목: 카드 쪽 기록은 `#번호`를 붙이고, 조각이 제목과 같으면 제목에 강조를 그린다. */
export function hitTitle(hit: SearchHit): string {
  if (hit.title) return hit.title;
  if (hit.kind === 'prompt') return '공유된 원문';
  if (hit.kind === 'session') return '요약 없는 세션';
  return hit.snippet ?? '';
}

/** 누가: 팀원 이름(나간 팀원 표시), 리뷰는 GitHub 아이디, 인수인계는 "넘겨준 → 넘겨받은". */
export function HitWho({ hit }: { hit: SearchHit }) {
  if (hit.kind === 'handoff') {
    return (
      <span className="inline-flex min-w-0 items-center gap-1">
        <span className="truncate">
          {hit.actor} → {hit.memberName}
        </span>
        {hit.memberLeft && <LeftBadge />}
      </span>
    );
  }
  const name = hit.memberName ?? hit.actor;
  if (!name) return null;
  return (
    <span className="inline-flex min-w-0 items-center gap-1">
      <Avatar name={name} size="xs" />
      <span className="truncate">{name}</span>
      {hit.memberLeft && <LeftBadge />}
    </span>
  );
}

interface SearchTabProps {
  me: MeResponse;
  accessKey: string;
  members: MemberInfo[];
  initial: SearchState;
  onOpenSession: (sessionPk: string) => void;
  onOpenCard: (cardNumber: number) => void;
}

const SELECT_CLASS =
  'h-8 w-full min-w-0 rounded-md border border-input bg-card px-2 text-base text-foreground focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none';

/** 검색 화면(팀 기록 › 검색). 상태는 주소(`?tab=search&q=…`)에 담아 링크로 나눌 수 있다. */
export function SearchTab({ me, accessKey, members, initial, onOpenSession, onOpenCard }: SearchTabProps) {
  const [state, setState] = useState<SearchState>(initial);
  const [hits, setHits] = useState<SearchHit[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [searched, setSearched] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const listRef = useRef<HTMLUListElement>(null);
  const qRef = useRef<HTMLInputElement>(null);
  const formId = useId();

  // 상태가 바뀌면 잠깐 기다렸다가 찾고 주소를 고친다(입력하는 동안 요청이 쌓이지 않게).
  useEffect(() => {
    try {
      window.history.replaceState(null, '', searchHref(state));
    } catch {
      /* 주소를 못 바꿔도 검색은 한다 */
    }
    if (isEmptySearch(state)) {
      setHits([]);
      setCursor(null);
      setSearched(false);
      setError(null);
      return;
    }
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      setLoading(true);
      setError(null);
      api
        .searchRecords(me.team.id, searchParams(state), accessKey, controller.signal)
        .then((res) => {
          if (controller.signal.aborted) return;
          setHits(Array.isArray(res?.items) ? res.items : []);
          setCursor(res?.nextCursor ?? null);
          setSearched(true);
        })
        .catch((err) => {
          if (controller.signal.aborted) return;
          setError(err instanceof ApiError ? err.message : '검색하지 못했어요.');
        })
        .finally(() => {
          if (!controller.signal.aborted) setLoading(false);
        });
    }, 250);
    return () => {
      controller.abort();
      window.clearTimeout(timer);
    };
  }, [state, me.team.id, accessKey]);

  const loadMore = useCallback(async () => {
    if (!cursor) return;
    const params = searchParams(state);
    params.set('cursor', cursor);
    setLoading(true);
    try {
      const res = await api.searchRecords(me.team.id, params, accessKey);
      setHits((prev) => [...prev, ...(res.items ?? [])]);
      setCursor(res.nextCursor ?? null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '더 불러오지 못했어요.');
    } finally {
      setLoading(false);
    }
  }, [cursor, state, me.team.id, accessKey]);

  function update(patch: Partial<SearchState>) {
    setState((s) => ({ ...s, ...patch }));
  }

  function toggleKind(kind: SearchKind) {
    setState((s) => ({ ...s, kinds: s.kinds.includes(kind) ? s.kinds.filter((k) => k !== kind) : [...s.kinds, kind] }));
  }

  function open(hit: SearchHit) {
    if (hit.target.sessionPk) onOpenSession(hit.target.sessionPk);
    else if (hit.target.cardNumber != null) onOpenCard(hit.target.cardNumber);
  }

  function focusResult(index: number) {
    const buttons = listRef.current?.querySelectorAll<HTMLButtonElement>('[data-result]');
    if (!buttons || buttons.length === 0) return;
    buttons[Math.max(0, Math.min(index, buttons.length - 1))].focus();
  }

  function handleListKey(e: KeyboardEvent<HTMLUListElement>) {
    const buttons = Array.from(listRef.current?.querySelectorAll<HTMLButtonElement>('[data-result]') ?? []);
    const index = buttons.indexOf(document.activeElement as HTMLButtonElement);
    if (index < 0) return;
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      focusResult(index + 1);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      if (index === 0) qRef.current?.focus();
      else focusResult(index - 1);
    }
  }

  const filtered = state.file.trim() || state.member || state.kinds.length > 0 || state.from || state.to;
  const examples: { label: string; hint: string; state: SearchState }[] = [
    { label: '결정', hint: '이거 전에 정했었나', state: { ...EMPTY_SEARCH, q: '결정' } },
    { label: 'README.md', hint: '이 파일 누가 언제 건드렸지', state: { ...EMPTY_SEARCH, file: 'README.md' } },
    me.member
      ? { label: `${me.member.name} · 지난 7일`, hint: '내가 지난주에 뭐 했지', state: { ...EMPTY_SEARCH, member: me.member.id, from: daysAgo(7) } }
      : { label: '직접 작업 · 지난 7일', hint: '지난주에 직접 고친 것', state: { ...EMPTY_SEARCH, kinds: ['commit'], from: daysAgo(7) } },
  ];

  return (
    <div className="flex flex-col gap-4">
      <form
        id={formId}
        role="search"
        aria-label="기록 검색"
        className="flex flex-col gap-3 rounded-lg border border-border bg-card p-3"
        onSubmit={(e) => {
          e.preventDefault();
          focusResult(0);
        }}
      >
        <div className="relative">
          <Search aria-hidden="true" className="pointer-events-none absolute top-2 left-2.5 size-4 text-muted-foreground" />
          <Input
            ref={qRef}
            type="search"
            aria-label="검색어"
            placeholder="낱말, 결정, 파일 이름… (여러 낱말은 모두 든 것만)"
            value={state.q}
            autoFocus={!initial.q && !initial.file}
            onChange={(e) => update({ q: e.target.value })}
            onKeyDown={(e) => {
              if (e.key === 'ArrowDown') {
                e.preventDefault();
                focusResult(0);
              }
            }}
            className="h-9 pl-8"
          />
        </div>
        <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)_minmax(0,1fr)]">
          <label className="flex flex-col gap-1 text-sm text-foreground-2">
            파일
            <Input
              aria-label="파일"
              placeholder="src/auth/** 또는 Login.tsx"
              value={state.file}
              onChange={(e) => update({ file: e.target.value })}
              className="font-mono"
            />
          </label>
          <label className="flex flex-col gap-1 text-sm text-foreground-2">
            사람
            <select aria-label="사람" value={state.member} onChange={(e) => update({ member: e.target.value })} className={SELECT_CLASS}>
              <option value="">모든 팀원</option>
              {/* 고르는 후보는 지금 팀원만(ui/02 나간 팀원 규칙). 링크로 나간 팀원이 이미 골라져 왔으면 그 한 명은 표시와 함께 남긴다. */}
              {members.filter((m) => !m.removedAt || m.id === state.member).map((m) => (
                <option key={m.id} value={m.id}>
                  {m.name}
                  {m.removedAt ? ' (나간 팀원)' : ''}
                </option>
              ))}
            </select>
          </label>
          <label className="flex flex-col gap-1 text-sm text-foreground-2">
            부터
            <Input type="date" aria-label="부터" value={state.from} max={state.to || undefined} onChange={(e) => update({ from: e.target.value })} />
          </label>
          <label className="flex flex-col gap-1 text-sm text-foreground-2">
            까지
            <Input type="date" aria-label="까지" value={state.to} min={state.from || undefined} onChange={(e) => update({ to: e.target.value })} />
          </label>
        </div>
        <div role="group" aria-label="종류" className="flex flex-wrap items-center gap-1.5">
          <button
            type="button"
            aria-pressed={state.kinds.length === 0}
            onClick={() => update({ kinds: [] })}
            className={chipClass(state.kinds.length === 0)}
          >
            모든 종류
          </button>
          {SEARCH_KINDS.map((k) => (
            <button key={k.id} type="button" aria-pressed={state.kinds.includes(k.id)} onClick={() => toggleKind(k.id)} className={chipClass(state.kinds.includes(k.id))}>
              {k.label}
            </button>
          ))}
          {filtered && (
            <button
              type="button"
              onClick={() => setState((s) => ({ ...EMPTY_SEARCH, q: s.q }))}
              className="ml-auto inline-flex h-7 items-center gap-1 rounded-md px-2 text-sm text-foreground-2 hover:bg-accent hover:text-foreground"
            >
              <X aria-hidden="true" className="size-3.5" />
              거르기 풀기
            </button>
          )}
        </div>
      </form>

      {error && <ErrorAlert>{error}</ErrorAlert>}

      {isEmptySearch(state) ? (
        <section aria-label="검색 안내" className="rounded-lg border border-dashed border-border bg-card px-4 py-5">
          <h2 className="m-0 text-lg font-semibold">팀 기록에서 찾기</h2>
          <p className="mt-1 mb-3 text-foreground-2">
            AI 세션 요약·바뀐 파일, 직접 작업 커밋, 카드와 카드 대화, 리뷰 의견, 인수인계, 팀에 공유된 원문을 한 번에 찾아요.
          </p>
          <ul aria-label="예시 검색" className="m-0 flex list-none flex-col gap-1.5 p-0 sm:flex-row sm:flex-wrap">
            {examples.map((ex) => (
              <li key={ex.label}>
                <button
                  type="button"
                  onClick={() => setState(ex.state)}
                  className="inline-flex h-8 items-center gap-2 rounded-md border border-border bg-background px-2.5 text-sm hover:bg-accent"
                >
                  <Search aria-hidden="true" className="size-3.5 text-muted-foreground" />
                  <span className="font-medium">{ex.label}</span>
                  <span className="text-muted-foreground">{ex.hint}</span>
                </button>
              </li>
            ))}
          </ul>
        </section>
      ) : searched && hits.length === 0 && !loading ? (
        <EmptyState>
          맞는 기록이 없어요. 낱말을 줄이거나{filtered ? ' 거르기를 풀어' : ' 다른 낱말로 찾아'} 보세요. 공유하지 않은 원문은 검색되지 않아요.
        </EmptyState>
      ) : (
        <section aria-label="검색 결과" aria-busy={loading} className="rounded-lg border border-border bg-card">
          <div className="flex items-center justify-between gap-2 border-b border-border px-3.5 py-2 text-sm text-muted-foreground">
            <span role="status">
              {loading && hits.length === 0 ? '찾는 중…' : `결과 ${hits.length}개${cursor ? ' 이상' : ''} · 최신순`}
            </span>
            <span className="hidden sm:inline">↑↓로 옮기고 Enter로 열어요</span>
          </div>
          <ul ref={listRef} onKeyDown={handleListKey} className="m-0 list-none p-0">
            {hits.map((hit) => (
              <ResultRow key={`${hit.kind}-${hit.id}`} hit={hit} onOpen={() => open(hit)} />
            ))}
          </ul>
          {cursor && (
            <div className="border-t border-border px-3.5 py-2 text-center">
              <Button type="button" variant="outline" size="sm" onClick={loadMore} disabled={loading}>
                {loading ? '불러오는 중…' : '더 보기'}
              </Button>
            </div>
          )}
        </section>
      )}
    </div>
  );
}

function chipClass(pressed: boolean): string {
  return cn(
    'inline-flex h-7 items-center rounded-full border px-2.5 text-sm',
    pressed ? 'border-primary bg-primary text-primary-foreground' : 'border-border bg-background text-foreground-2 hover:bg-accent hover:text-foreground',
  );
}

function ResultRow({ hit, onOpen }: { hit: SearchHit; onOpen: () => void }) {
  const title = hitTitle(hit);
  const snippetIsTitle = hit.snippet != null && hit.snippet === title;
  const label = fieldLabel(hit.field);
  const cardRef = hit.kind !== 'session' && hit.kind !== 'commit' && hit.kind !== 'prompt' && hit.target.cardNumber != null;
  const extra = hit.fileCount - hit.files.length;
  return (
    <li className="border-b border-border last:border-b-0">
      <button
        type="button"
        data-result
        onClick={onOpen}
        className="flex w-full cursor-pointer flex-col gap-1 px-3.5 pt-2.5 pb-1.5 text-left hover:bg-accent focus-visible:outline-offset-[-2px]"
      >
        <span className="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-muted-foreground">
          <KindTag kind={hit.kind} />
          <HitWho hit={hit} />
          {hit.kind === 'review' && hit.target.prNumber != null && <span className="font-mono">PR #{hit.target.prNumber}</span>}
          {hit.kind === 'commit' && hit.target.commitHash && <span className="font-mono">{hit.target.commitHash}</span>}
          <time className="ml-auto font-mono" dateTime={hit.at}>
            {formatShortTime(hit.at)}
          </time>
        </span>
        <span className="font-medium break-words">
          {cardRef && <span className="mr-1 font-mono text-muted-foreground">#{hit.target.cardNumber}</span>}
          {snippetIsTitle ? <Highlighted text={title} hit={hit} /> : title}
        </span>
        {hit.snippet && !snippetIsTitle && (
          <span className="text-sm break-words text-foreground-2">
            {label && <span className="mr-1.5 text-muted-foreground">{label}</span>}
            <Highlighted text={hit.snippet} hit={hit} />
          </span>
        )}
      </button>
      {hit.files.length > 0 && (
        <div className="flex flex-wrap items-center gap-1 px-3.5 pb-2.5">
          {hit.files.map((f) => (
            <FileChip key={f} path={f} className="rounded-sm bg-muted px-1.5 text-xs" />
          ))}
          {extra > 0 && <span className="text-sm text-muted-foreground">+{extra}개</span>}
        </div>
      )}
    </li>
  );
}

/** 결과 한 줄 요약(⌘K 창 미리 보기용). */
export function HitPreview({ hit }: { hit: SearchHit }): ReactNode {
  const title = hitTitle(hit);
  const snippetIsTitle = hit.snippet != null && hit.snippet === title;
  return (
    <span className="flex min-w-0 flex-1 flex-col">
      <span className="flex min-w-0 items-center gap-1.5">
        <KindTag kind={hit.kind} />
        <span className="truncate">
          {hit.target.cardNumber != null && hit.kind !== 'session' && hit.kind !== 'commit' && hit.kind !== 'prompt' && (
            <span className="mr-1 font-mono text-muted-foreground">#{hit.target.cardNumber}</span>
          )}
          {snippetIsTitle ? <Highlighted text={title} hit={hit} /> : title}
        </span>
      </span>
      {hit.snippet && !snippetIsTitle && (
        <span className="truncate text-sm text-muted-foreground">
          <Highlighted text={hit.snippet} hit={hit} />
        </span>
      )}
    </span>
  );
}
