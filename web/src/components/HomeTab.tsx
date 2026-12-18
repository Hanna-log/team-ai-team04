import { useCallback, useEffect, useId, useMemo, useState, type ComponentType, type ReactNode, type SVGProps } from 'react';
import {
  ArrowRight,
  AtSign,
  ChevronRight,
  CircleCheck,
  CircleDot,
  CircleX,
  FileText,
  GitCommit,
  Handshake,
  Layers,
  Ban,
  ShieldAlert,
} from 'lucide-react';
import { api, ApiError } from '@/api';
import { agentLabel, formatActivityTime, formatRelative, isDayOnly, NO_AI } from '@/format';
import { cn } from '@/lib/utils';
import { josa, withJosa } from '@/lib/josa';
import type {
  CardStatusApi,
  HomeInboxItem,
  HomeMyCard,
  HomeOverlapLine,
  HomePerson,
  HomeRecordRow,
  HomeView,
  MeResponse,
  MemberInfo,
  WorkingNowWorker,
} from '@/types';
import { Avatar } from './Avatar';
import { EmptyState, ErrorAlert, isLeft, isLeftName, KitOutdatedBadge, LeftBadge } from './common';
import { FileChip } from './FileChip';
import { StatusBadge, type CardStatus } from './StatusBadge';
import { UndoToast, type Undoable } from './UndoToast';

/** 홈 화면 구역 안에서 쓰는 작은 표시(아이콘 + 글자 + 색). */
type Tone = 'overlap' | 'rule' | 'fail' | 'ok' | 'context' | 'neutral';

const TONE: Record<Tone, string> = {
  overlap: 'text-signal-overlap bg-signal-overlap-bg border-signal-overlap-border',
  rule: 'text-signal-unapproved-rule bg-signal-unapproved-rule-bg border-signal-unapproved-rule-border',
  fail: 'text-signal-check-failed bg-signal-check-failed-bg border-signal-check-failed-border',
  ok: 'text-signal-check-passed bg-signal-check-passed-bg border-signal-check-passed-border',
  context: 'text-signal-context bg-signal-context-bg border-signal-context-border',
  neutral: 'text-foreground-2 bg-muted border-border font-medium',
};

function Tag({
  tone,
  icon: Icon,
  compact = false,
  children,
}: {
  tone: Tone;
  icon: ComponentType<SVGProps<SVGSVGElement>>;
  /** true면 좁은 화면(640px 미만)에서 아이콘만 보이고 글자는 `sr-only`로 남긴다. */
  compact?: boolean;
  children: ReactNode;
}) {
  return (
    <span
      data-tone={tone}
      className={cn(
        'inline-flex shrink-0 items-center justify-center gap-1 rounded-full border text-xs leading-5 font-semibold whitespace-nowrap',
        compact ? 'size-5.5 sm:size-auto sm:px-2' : 'px-2',
        TONE[tone],
      )}
    >
      <Icon aria-hidden="true" className="size-3" />
      <span data-tag-label className={compact ? 'sr-only sm:not-sr-only' : undefined}>
        {children}
      </span>
    </span>
  );
}

const SMALL_BUTTON =
  'inline-flex h-6.5 shrink-0 items-center rounded-md border border-border bg-card px-2.5 text-sm font-medium text-foreground-2 hover:bg-accent hover:text-foreground disabled:opacity-50';

const STATUS_UI: Record<CardStatusApi, CardStatus> = {
  TODO: 'todo',
  IN_PROGRESS: 'in-progress',
  IN_REVIEW: 'in-review',
  DONE: 'done',
};

function baseName(path: string): string {
  const clean = path.replace(/\/+$/, '');
  const i = clean.lastIndexOf('/');
  return i >= 0 && i < clean.length - 1 ? clean.slice(i + 1) : path;
}

/** 지금 작업 중 스트립·겹침 줄의 도구 이름 */
export function toolLabel(kind: string | null, source: string | null): string {
  if (kind === 'AI_SESSION') return 'AI 세션';
  if (kind === 'HUMAN_WORK') return source === 'ide' ? 'IntelliJ · AI 안 씀' : 'git · 직접 작업';
  if (kind === 'CARD_SCOPE') return '카드 범위만';
  return '';
}

const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'];

function two(n: number) {
  return String(n).padStart(2, '0');
}

function todayLine(now: Date) {
  return `${two(now.getMonth() + 1)}/${two(now.getDate())} (${WEEKDAYS[now.getDay()]}) ${two(now.getHours())}:${two(now.getMinutes())}`;
}

function dayKey(d: Date) {
  return `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}`;
}

function dayLabel(iso: string, now: Date) {
  const d = new Date(iso);
  const today = dayKey(now);
  const y = new Date(now);
  y.setDate(now.getDate() - 1);
  if (dayKey(d) === today) return '오늘';
  if (dayKey(d) === dayKey(y)) return '어제';
  return `${two(d.getMonth() + 1)}/${two(d.getDate())} (${WEEKDAYS[d.getDay()]})`;
}

function clock(iso: string) {
  const d = new Date(iso);
  return `${two(d.getHours())}:${two(d.getMinutes())}`;
}

interface HomeTabProps {
  me: MeResponse;
  accessKey: string;
  members: MemberInfo[];
  /** 계획판에서 카드 하나를 대화와 함께 연다 */
  onOpenCard: (cardNumber: number) => void;
  onOpenRule: (path: string) => void;
  onOpenTimeline: () => void;
  onOpenBoard: () => void;
  onOpenWorkingNow: () => void;
  /** '받기'·'알고 진행' 뒤 되돌리기 알림을 화면 틀에 띄운다(화면을 옮겨도 남게). 없으면 홈 안에 띄운다. */
  onUndoable?: (item: Undoable) => void;
  /** 시계(테스트용) */
  now?: () => Date;
}

/** 홈(오늘) 화면 — 시안 C: 인사 줄, 지금 작업 중(겹침 한 줄), 나에게 온 것, 내 카드, 팀 기록. */
export function HomeTab({
  me,
  accessKey,
  members,
  onOpenCard,
  onOpenRule,
  onOpenTimeline,
  onOpenBoard,
  onOpenWorkingNow,
  onUndoable,
  now = () => new Date(),
}: HomeTabProps) {
  const [home, setHome] = useState<HomeView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  // 되돌리기 알림: 화면 틀(App)이 주면 화면을 옮겨도 남고, 없으면(단독 렌더) 여기서 보인다.
  const [localUndo, setLocalUndo] = useState<Undoable | null>(null);
  const showUndo = onUndoable ?? setLocalUndo;

  const load = useCallback(async () => {
    try {
      const view = await api.getHome(me.team.id, accessKey);
      setHome(normalize(view));
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '오늘 화면을 불러오지 못했습니다.');
    }
  }, [me.team.id, accessKey]);

  useEffect(() => {
    void load();
    const timer = window.setInterval(() => void load(), 60_000);
    return () => window.clearInterval(timer);
  }, [load]);

  const isMember = me.kind === 'MEMBER';
  const at = now();

  /** 미리 보기에서 고친 문장을 내 카드 대화에 보낸다. 보냈으면 true. */
  async function handleNotify(line: HomeOverlapLine, body: string): Promise<boolean> {
    const mine = line.workers.find((w) => w.memberId === me.member?.id && w.card);
    if (!mine?.card || !body.trim()) return false;
    setBusy('notify');
    try {
      await api.writeComment(mine.card.id, body.trim(), accessKey);
      setNotice(`#${mine.card.number} 카드 대화에 알렸어요.`);
      return true;
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '카드 대화에 알리지 못했습니다.');
      return false;
    } finally {
      setBusy(null);
    }
  }

  async function handleContinue(line: HomeOverlapLine) {
    setBusy('continue');
    try {
      const res = await api.continueOverlap(me.team.id, line.path, accessKey);
      setHome((h) => (h ? { ...h, overlaps: h.overlaps.filter((o) => o.path !== line.path) } : h));
      const undoIds = Array.isArray(res?.undoIds) ? res.undoIds : [];
      if (undoIds.length > 0) {
        setNotice(null);
        showUndo({
          message: '알고 진행한다고 카드 활동에 남겼어요.',
          undo: async () => {
            await api.undoContinueOverlap(me.team.id, undoIds, accessKey);
            void load();
          },
        });
      } else {
        setNotice('알고 진행한다고 카드 활동에 남겼어요.');
      }
      void load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '알고 진행을 남기지 못했습니다.');
    } finally {
      setBusy(null);
    }
  }

  async function handleInbox(item: HomeInboxItem) {
    if (item.kind === 'RULE_APPROVAL') {
      onOpenRule(item.text);
      return;
    }
    if (item.kind === 'HANDOFF' && item.key) {
      const key = item.key;
      setBusy(key);
      try {
        await api.markInboxDone(me.team.id, key, accessKey);
        setHome((h) => (h ? { ...h, inbox: h.inbox.filter((i) => i.key !== key) } : h));
      } catch (err) {
        setError(err instanceof ApiError ? err.message : '받기를 남기지 못했습니다.');
        setBusy(null);
        return;
      }
      setBusy(null);
      showUndo({
        message: item.card ? `#${item.card.number} 인수인계를 받았어요.` : '인수인계를 받았어요.',
        undo: async () => {
          await api.undoInboxDone(me.team.id, key, accessKey);
          void load();
        },
      });
    }
    if (item.card) onOpenCard(item.card.number);
  }

  if (!home) {
    return (
      <>
        {error && <ErrorAlert>{error}</ErrorAlert>}
        {!error && <EmptyState>오늘 화면을 불러오는 중입니다…</EmptyState>}
      </>
    );
  }

  const myOverlaps = isMember ? home.overlaps.filter((o) => o.mine) : home.overlaps;
  const count = home.inbox.length + myOverlaps.length;
  const who = isMember ? `${home.viewer.memberName ?? me.member?.name ?? ''} 님` : '팀 전체';

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-baseline gap-x-2.5 gap-y-1">
        <h1 className="m-0 text-xl font-bold tracking-tight">
          {count > 0 ? `${who}, 확인할 게 ${count}개 있어요` : `${who}, 지금 확인할 게 없어요`}
        </h1>
        <p className="m-0 text-sm text-muted-foreground">
          <time className="font-mono" dateTime={at.toISOString()}>
            {todayLine(at)}
          </time>{' '}
          · 팀원 {home.memberCount}명 중 {home.workingCount}명 작업 중
        </p>
      </div>
      {error && <ErrorAlert>{error}</ErrorAlert>}
      {notice && (
        <p role="status" className="m-0 text-sm text-signal-check-passed">
          {notice}
        </p>
      )}

      {/* 좁은 화면(640px 미만)에서는 할 일(나에게 온 것)이 먼저, 넓은 화면은 시안 C 순서(지금 작업 중 → 나에게 온 것·내 카드). */}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-2" data-testid="home-layout">
        <div className="order-2 min-w-0 sm:order-1 lg:col-span-2">
          <LiveSection
            home={home}
            me={me}
            members={members}
            busy={busy}
            onNotify={handleNotify}
            onContinue={handleContinue}
            onOpenWorkingNow={onOpenWorkingNow}
          />
        </div>
        <div className="order-1 flex min-w-0 flex-col sm:order-2">
          <InboxPanel items={home.inbox} isMember={isMember} busy={busy} members={members} onAct={handleInbox} />
        </div>
        <div className="order-3 flex min-w-0 flex-col">
          <MyCardsPanel cards={home.myCards} isMember={isMember} onOpenBoard={onOpenBoard} onOpenCard={onOpenCard} />
        </div>
        <div className="order-4 min-w-0 lg:col-span-2">
          <RecordsPanel records={home.records} now={at} members={members} onMore={onOpenTimeline} />
        </div>
      </div>
      {!onUndoable && <UndoToast item={localUndo} onClose={() => setLocalUndo(null)} />}
    </div>
  );
}

/** 옛 서버나 가짜 응답에서 빠진 칸을 빈 값으로 채운다. */
function normalize(raw: unknown): HomeView {
  const v = (raw && typeof raw === 'object' && !Array.isArray(raw) ? raw : {}) as Partial<HomeView>;
  return {
    viewer: v.viewer ?? { kind: 'TEAM', memberId: null, memberName: null },
    memberCount: v.memberCount ?? 0,
    workingCount: v.workingCount ?? 0,
    people: Array.isArray(v.people) ? v.people : [],
    overlaps: Array.isArray(v.overlaps) ? v.overlaps : [],
    inbox: Array.isArray(v.inbox) ? v.inbox : [],
    myCards: Array.isArray(v.myCards) ? v.myCards : [],
    records: Array.isArray(v.records) ? v.records : [],
  };
}

/** "카드 대화에 알리기" 미리 보기의 처음 문장: 겹친 팀원을 @로 부르고 파일을 적는다. */
export function notifyText(line: HomeOverlapLine, myId: string | null): string {
  const others = line.workers.filter((w) => w.memberId !== myId).map((w) => `@${w.memberName}`);
  return `${others.join(' ')} ${line.path} 파일을 같이 고치고 있어요. 순서를 맞춰요.`;
}

function workerText(w: WorkingNowWorker) {
  const tool = w.kind === 'HUMAN_WORK' ? '직접 작업' : toolLabel(w.kind, null);
  const parts = [w.card ? `#${w.card.number}` : null, tool].filter(Boolean);
  return `${w.memberName}(${parts.join(', ')})`;
}

function LiveSection({
  home,
  me,
  members,
  busy,
  onNotify,
  onContinue,
  onOpenWorkingNow,
}: {
  home: HomeView;
  me: MeResponse;
  members: MemberInfo[];
  busy: string | null;
  onNotify: (line: HomeOverlapLine, body: string) => Promise<boolean>;
  onContinue: (line: HomeOverlapLine) => void;
  onOpenWorkingNow: () => void;
}) {
  const line = home.overlaps[0];
  const more = home.overlaps.length - 1;
  const myCard = line?.workers.find((w) => w.memberId === me.member?.id && w.card)?.card ?? null;
  /** 알리기 미리 보기: 보낼 문장(열려 있지 않으면 null). */
  const [draft, setDraft] = useState<string | null>(null);
  const draftId = useId();

  async function send() {
    if (!line || draft === null) return;
    if (await onNotify(line, draft)) setDraft(null);
  }

  return (
    <section aria-labelledby="home-live-h">
      <div className="mb-2 flex items-center justify-between gap-2">
        <h2 id="home-live-h" className="m-0 flex items-center gap-1.5 text-sm font-semibold text-foreground-2">
          <span aria-hidden="true" className="inline-block size-1.5 rounded-full bg-live" />
          지금 작업 중
        </h2>
        <button type="button" className="text-sm text-muted-foreground underline-offset-2 hover:text-foreground hover:underline" onClick={onOpenWorkingNow}>
          파일별로 보기
        </button>
      </div>
      {line && (
        <div
          role="status"
          data-testid="overlap-line"
          className="flex flex-wrap items-center gap-2.5 rounded-t-lg border border-signal-overlap-border bg-signal-overlap-bg px-3 py-2 text-sm text-signal-overlap"
        >
          <Layers aria-hidden="true" className="size-3.5 shrink-0" />
          <strong className="shrink-0 whitespace-nowrap">겹침</strong>
          <FileChip path={line.path} className="min-w-0 rounded-sm border border-signal-overlap-border bg-card px-1.5">
            {line.path}
            {line.planned && ' (예정 범위)'}
          </FileChip>
          <span className="min-w-0">{line.workers.map(workerText).join(' · ')}</span>
          {more > 0 && (
            <button type="button" className="underline underline-offset-2" onClick={onOpenWorkingNow}>
              겹친 파일 {more}개 더
            </button>
          )}
          {me.kind === 'MEMBER' && line.mine && (
            <div className="ml-auto flex flex-wrap gap-1.5">
              {myCard && (
                <button
                  type="button"
                  className={cn(SMALL_BUTTON, 'border-signal-overlap-border text-signal-overlap')}
                  disabled={busy !== null}
                  aria-expanded={draft !== null}
                  aria-controls={draftId}
                  onClick={() => setDraft((d) => (d === null ? notifyText(line, me.member?.id ?? null) : null))}
                >
                  #{myCard.number} 대화에 알리기
                </button>
              )}
              <button
                type="button"
                className={cn(SMALL_BUTTON, 'border-signal-overlap-border text-signal-overlap')}
                disabled={busy !== null}
                onClick={() => onContinue(line)}
              >
                알고 진행
              </button>
            </div>
          )}
        </div>
      )}
      {line && myCard && draft !== null && (
        <form
          id={draftId}
          aria-label={`#${myCard.number} 카드 대화에 보낼 문장`}
          className="flex flex-col gap-2 border-x border-signal-overlap-border bg-card px-3 py-2.5"
          onSubmit={(e) => {
            e.preventDefault();
            void send();
          }}
        >
          <label htmlFor={`${draftId}-text`} className="text-sm font-semibold text-foreground-2">
            #{myCard.number} 카드 대화에 이렇게 보내요
          </label>
          <textarea
            id={`${draftId}-text`}
            rows={3}
            maxLength={2000}
            autoFocus
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Escape') {
                e.preventDefault();
                setDraft(null);
              }
            }}
            className="w-full rounded-md border border-input bg-background px-2.5 py-1.5 text-base outline-none focus-visible:border-ring"
          />
          <div className="flex justify-end gap-1.5">
            <button type="button" className={SMALL_BUTTON} onClick={() => setDraft(null)}>
              취소
            </button>
            <button
              type="submit"
              disabled={busy !== null || !draft.trim()}
              className={cn(SMALL_BUTTON, 'border-transparent bg-primary text-primary-foreground hover:bg-primary hover:text-primary-foreground hover:opacity-90')}
            >
              보내기
            </button>
          </div>
        </form>
      )}
      {home.people.length === 0 ? (
        <EmptyState className={cn(line && 'rounded-t-none')}>아직 팀원이 없어요. 설정에서 팀원을 추가해요.</EmptyState>
      ) : (
        // 좁은 화면에서는 한 줄 가로 스크롤(키보드로도 넘기게 포커스 가능), 넓은 화면은 칸 나눔.
        <ul
          aria-label="팀원별 지금 작업"
          tabIndex={0}
          className={cn(
            'm-0 flex list-none snap-x snap-mandatory overflow-x-auto rounded-lg border border-border bg-card p-0 sm:grid sm:grid-cols-[repeat(auto-fit,minmax(min(13.75rem,100%),1fr))] sm:overflow-hidden',
            line && 'rounded-t-none border-t-0',
          )}
        >
          {home.people.map((p) => (
            <PersonTile key={p.memberId} person={p} agent={members.find((m) => m.id === p.memberId)?.agent ?? null} />
          ))}
        </ul>
      )}
    </section>
  );
}

function PersonTile({ person: p, agent }: { person: HomePerson; agent: string | null }) {
  // 'AI 안 씀'으로 등록한 팀원은 AI 세션이 아닌 작업에 늘 'AI 안 씀'을 붙인다(쉬는 중이면 그것만).
  const noAi = agent === NO_AI && p.kind !== 'AI_SESSION';
  const tool = noAi
    ? p.kind === 'HUMAN_WORK'
      ? `${p.source === 'ide' ? 'IntelliJ' : 'git'} · ${agentLabel(NO_AI)}`
      : agentLabel(NO_AI)
    : p.kind && p.kind !== 'AI_SESSION' // AI 세션은 아래 상태 글자에 이미 나온다.
      ? toolLabel(p.kind, p.source)
      : '';
  const status = !p.kind
    ? '쉬는 중'
    : p.kind === 'AI_SESSION'
      ? 'AI 세션'
      : p.kind === 'HUMAN_WORK'
        ? '직접 작업'
        : '세션 없음';
  const nameId = useId();
  return (
    // 이름만 가리켜서 칸 안의 카드·파일·상태 글자를 낭독기가 그대로 읽게 한다.
    <li
      aria-labelledby={nameId}
      className={cn(
        'relative flex w-60 shrink-0 snap-start flex-col gap-1.5 border-r border-border px-3.5 py-3 last:border-r-0 sm:w-auto sm:border-b sm:last:border-r',
        p.overlap && 'before:absolute before:inset-x-0 before:top-0 before:h-0.5 before:bg-signal-overlap-border',
      )}
    >
      {/* 좁은 칸(390px 가로 스크롤, ui/02)에 키트 표시(ops/01)까지 붙으면 이름이 세로로 깨지지 않게 줄을 넘긴다. */}
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
        <Avatar name={p.name} live={p.working} />
        <span id={nameId} className={cn('font-semibold whitespace-nowrap', !p.working && 'text-muted-foreground')}>
          {p.name}
        </span>
        {p.kitOutdated && <KitOutdatedBadge />}
        {tool && (
          <span
            className={cn(
              'ml-auto rounded-sm px-1.5 text-xs whitespace-nowrap',
              p.kind === 'HUMAN_WORK' ? 'bg-signal-context-bg text-signal-context' : 'bg-muted text-foreground-2',
            )}
          >
            {tool}
          </span>
        )}
      </div>
      <div className={cn('truncate text-sm', p.working ? 'text-foreground-2' : 'text-muted-foreground')}>
        {p.card ? (
          <>
            <b className="font-mono font-medium text-muted-foreground">#{p.card.number}</b> {p.card.title}
          </>
        ) : (
          '연결된 카드 없음'
        )}
      </div>
      <div className="flex items-center gap-1.5 truncate text-sm">
        {p.file ? (
          <>
            <FileText aria-hidden="true" className="size-3 shrink-0 text-muted-foreground" />
            <FileChip path={p.file} className="truncate">
              {/* 예정 범위는 경로 패턴(src/search/**)이라 끝 조각만 보이면 '**'가 된다. */}
              {p.filePlanned && p.file.includes('*') ? p.file : baseName(p.file)}
            </FileChip>
            {p.filePlanned && <span className="text-muted-foreground">· 예정</span>}
            {p.fileCount > 1 && <span className="font-mono text-muted-foreground">+{p.fileCount - 1}</span>}
            {p.overlap && <span className="sr-only">겹침</span>}
          </>
        ) : (
          <span className="text-muted-foreground">지금 여는 파일 없음</span>
        )}
      </div>
      <div className="flex justify-between gap-1.5 text-sm text-muted-foreground">
        <span>{status}</span>
        {p.lastActiveAt && (
          <time className="font-mono" dateTime={p.lastActiveAt}>
            {isDayOnly(p.lastActiveAt) ? formatActivityTime(p.lastActiveAt) : formatRelative(p.lastActiveAt)}
          </time>
        )}
      </div>
    </li>
  );
}

function Panel({
  id,
  title,
  count,
  side,
  children,
}: {
  id: string;
  title: string;
  count?: number;
  side?: ReactNode;
  children: ReactNode;
}) {
  return (
    <section aria-labelledby={id} className="flex flex-col overflow-hidden rounded-lg border border-border bg-card">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border px-3.5 py-2.5">
        <h2 id={id} className="m-0 flex items-center gap-2 text-base font-semibold">
          {title}
          {count !== undefined && <span className="font-mono text-xs font-semibold text-muted-foreground">{count}</span>}
        </h2>
        {side}
      </div>
      {children}
    </section>
  );
}

const INBOX_TAG: Record<HomeInboxItem['kind'], { tone: Tone; icon: ComponentType<SVGProps<SVGSVGElement>>; label: string }> = {
  MENTION: { tone: 'neutral', icon: AtSign, label: '@부름' },
  RULE_APPROVAL: { tone: 'rule', icon: ShieldAlert, label: '규칙 승인' },
  HANDOFF: { tone: 'context', icon: Handshake, label: '인수인계' },
};

function InboxPanel({
  items,
  isMember,
  busy,
  members,
  onAct,
}: {
  items: HomeInboxItem[];
  isMember: boolean;
  busy: string | null;
  /** 나간 팀원까지('나간 팀원' 표시용) */
  members: MemberInfo[];
  onAct: (item: HomeInboxItem) => void;
}) {
  return (
    <Panel
      id="home-inbox-h"
      title={isMember ? '나에게 온 것' : '팀에 온 것'}
      count={items.length}
      side={<span className="text-sm text-muted-foreground">처리하면 사라져요</span>}
    >
      {items.length === 0 ? (
        <EmptyState className="m-3">
          {isMember
            ? '나에게 온 것이 없어요. @부름, 규칙 승인 요청, 인수인계가 오면 여기에 모여요.'
            : '팀에 온 것이 없어요. 공용 규칙 승인 대기가 생기면 여기에 보여요.'}
        </EmptyState>
      ) : (
        <ul className="m-0 list-none p-0">
          {items.map((item) => {
            const tag = INBOX_TAG[item.kind];
            return (
              <li
                key={`${item.kind}-${item.key ?? item.versionId}`}
                className="grid grid-cols-[4.5rem_minmax(0,1fr)] items-center gap-2.5 border-b border-border px-3.5 py-2.5 last:border-b-0 hover:bg-accent sm:grid-cols-[4.5rem_minmax(0,1fr)_auto]"
              >
                <Tag tone={tag.tone} icon={tag.icon}>
                  {tag.label}
                </Tag>
                <div className="min-w-0">
                  <div className="truncate font-medium">
                    {item.kind === 'MENTION' && `"${item.text}"`}
                    {item.kind === 'RULE_APPROVAL' && (
                      <>
                        <span className="font-mono">{item.text}</span> 새 버전 <span className="font-mono">v{item.versionNo}</span>
                        {item.suspicious && ' · 숨은 지시 의심'}
                      </>
                    )}
                    {item.kind === 'HANDOFF' && item.card && (
                      <>
                        <span className="font-mono">#{item.card.number}</span> {withJosa(item.card.title, '을/를')} 넘겨받았어요
                      </>
                    )}
                  </div>
                  <div className="mt-0.5 flex items-center gap-1.5 truncate text-sm text-muted-foreground">
                    {item.fromName && <Avatar name={item.fromName} size="xs" />}
                    <span className="truncate">
                      {item.fromName ?? '알 수 없음'}
                      {isLeftName(members, item.fromName) && <LeftBadge />}
                      {item.kind === 'MENTION' && item.card && (
                        <>
                          {' · '}
                          <span className="font-mono">#{item.card.number}</span> {item.card.title}
                        </>
                      )}
                      {item.kind === 'RULE_APPROVAL' && ' · 승인 전에는 AI 세션 문맥에 주의 한 줄이 붙어요'}
                      {item.kind === 'HANDOFF' && item.remainingCount > 0 && ` · 남은 일 ${item.remainingCount}개`}
                      {' · '}
                      <time dateTime={item.at}>{formatRelative(item.at)}</time>
                    </span>
                  </div>
                </div>
                <button
                  type="button"
                  className={cn(SMALL_BUTTON, 'col-start-2 justify-self-start sm:col-start-auto')}
                  disabled={busy !== null && busy === item.key}
                  onClick={() => onAct(item)}
                >
                  {item.kind === 'MENTION' ? '답장' : item.kind === 'HANDOFF' ? '받기' : isMember ? '보고 승인' : '보기'}
                </button>
              </li>
            );
          })}
        </ul>
      )}
    </Panel>
  );
}

function MyCardsPanel({
  cards,
  isMember,
  onOpenBoard,
  onOpenCard,
}: {
  cards: HomeMyCard[];
  isMember: boolean;
  onOpenBoard: () => void;
  onOpenCard: (n: number) => void;
}) {
  return (
    <Panel
      id="home-mine-h"
      title="내 카드"
      count={isMember ? cards.length : undefined}
      side={
        <button type="button" className="text-sm text-muted-foreground underline-offset-2 hover:text-foreground hover:underline" onClick={onOpenBoard}>
          계획판에서 보기
        </button>
      }
    >
      {!isMember ? (
        <EmptyState className="m-3">팀 키로 볼 때는 내 카드가 없어요. 팀 카드는 계획판에서 봐요.</EmptyState>
      ) : cards.length === 0 ? (
        <EmptyState className="m-3">맡은 진행 중·할 일 카드가 없어요. 계획판에서 카드를 맡거나 새 카드를 만들어요.</EmptyState>
      ) : (
        <ul className="m-0 list-none p-0">
          {cards.map((c) => (
            <MyCardItem key={c.id} card={c} onOpen={() => onOpenCard(c.number)} />
          ))}
        </ul>
      )}
    </Panel>
  );
}

function NextContext({ card }: { card: HomeMyCard }) {
  const { reviewTodos, comments, handoff, overlaps } = card.next;
  const items: ReactNode[] = [];
  const byPr = new Map<string, { count: number; authors: Set<string> }>();
  for (const t of reviewTodos) {
    const k = t.prNumber ? `PR #${t.prNumber}` : 'PR';
    const e = byPr.get(k) ?? { count: 0, authors: new Set<string>() };
    e.count++;
    e.authors.add(t.author);
    byPr.set(k, e);
  }
  byPr.forEach((e, k) =>
    items.push(
      <>
        {k} 리뷰의 고칠 것 {e.count}개 <span className="text-muted-foreground">· {[...e.authors].join(', ')}</span>
      </>,
    ),
  );
  for (const o of overlaps) {
    items.push(
      <>
        {withJosa(o.withMemberName, '이/가')} <span className="font-mono">{baseName(o.path)}</span>
        {josa(baseName(o.path), '을/를')}
        {o.withKind === 'CARD_SCOPE' ? ' 맡은 범위에 두고 있어요' : ' 고치는 중'}{' '}
        <span className="text-muted-foreground">· 작업 전 겹침 경고</span>
      </>,
    );
  }
  if (comments.length > 0) {
    const last = comments[comments.length - 1];
    const one = last.body.replace(/\s+/g, ' ');
    items.push(
      <>
        카드 대화 {comments.length}개: "{one.length > 40 ? `${one.slice(0, 39)}…` : one}"{' '}
        <span className="text-muted-foreground">· {last.memberName}</span>
      </>,
    );
  }
  if (handoff && handoff.sessions.length > 0) {
    const names = [...new Set(handoff.sessions.map((s) => s.memberName))].join(', ');
    items.push(
      <>
        인수인계: 이전 담당자 세션 {handoff.sessions.length}개 요약 <span className="text-muted-foreground">· {names}</span>
      </>,
    );
  }
  if (items.length === 0) return null;
  return (
    <div className="rounded-md border border-dashed border-signal-context-border bg-signal-context-bg px-2.5 py-2 text-sm text-foreground">
      <div className="mb-1 flex items-center gap-1.5 text-sm font-semibold text-signal-context">
        <ArrowRight aria-hidden="true" className="size-3" />
        다음 AI 세션에 자동으로 넘어갈 것 <span className="font-mono">{items.length}</span>
      </div>
      <ul className="m-0 pl-4">
        {items.map((node, i) => (
          <li key={i} className="my-px">
            {node}
          </li>
        ))}
      </ul>
    </div>
  );
}

function MyCardItem({ card, onOpen }: { card: HomeMyCard; onOpen: () => void }) {
  return (
    <li className="flex flex-col gap-2 border-b border-border px-3.5 py-3 last:border-b-0">
      <div className="flex items-center gap-2">
        <span className="shrink-0 font-mono text-sm whitespace-nowrap text-muted-foreground">#{card.number}</span>
        <button type="button" className="min-w-0 flex-1 truncate text-left font-semibold hover:underline" onClick={onOpen}>
          {card.title}
        </button>
        {card.overlap && (
          <Tag tone="overlap" icon={Layers}>
            겹침
          </Tag>
        )}
        <StatusBadge status={STATUS_UI[card.status] ?? 'todo'} />
      </div>
      <div className="text-sm text-foreground-2">
        {card.lastSession ? (
          <>
            <span className="text-muted-foreground">{card.lastSession.active ? '지금 세션 ·' : '마지막 세션 ·'}</span>{' '}
            {card.lastSession.text ?? (card.lastSession.active ? '진행 중이에요. 끝나면 요약이 붙어요' : '요약 없음')}
          </>
        ) : (
          <span className="text-muted-foreground">아직 세션 없음</span>
        )}
      </div>
      <NextContext card={card} />
    </li>
  );
}

type RecordFilter = 'all' | 'ai' | 'human' | 'warn';

const FILTERS: { id: RecordFilter; label: string }[] = [
  { id: 'all', label: '전체' },
  { id: 'ai', label: 'AI 세션' },
  { id: 'human', label: '직접 작업' },
  { id: 'warn', label: '실패·막힘' },
];

function isWarn(r: HomeRecordRow) {
  const s = r.session;
  return s.lastTestResult === 'failed' || s.archCheck?.result === 'failed' || s.structured?.status === 'blocked';
}

function recordTag(r: HomeRecordRow): { tone: Tone; icon: ComponentType<SVGProps<SVGSVGElement>>; label: string } {
  const s = r.session;
  if (s.archCheck?.result === 'failed') return { tone: 'fail', icon: CircleX, label: '검사 실패' };
  if (s.lastTestResult === 'failed') return { tone: 'fail', icon: CircleX, label: '테스트 실패' };
  if (s.structured?.status === 'blocked') return { tone: 'fail', icon: Ban, label: '막힘' };
  if (s.commit) return { tone: 'neutral', icon: GitCommit, label: '커밋' };
  // 요약이 있으면 팀 기록 화면처럼 요약의 상태를 따른다. 세션이 안 닫혔다는 이유로 '진행 중'이면 두 화면이 서로 다르게 보인다.
  const inProgress = s.structured?.status ? s.structured.status === 'in_progress' : !s.closed;
  if (inProgress) return { tone: 'neutral', icon: CircleDot, label: '진행 중' };
  return { tone: 'ok', icon: CircleCheck, label: '완료' };
}

function recordTitle(r: HomeRecordRow) {
  const s = r.session;
  if (s.commit) return s.commit.message ?? '(메시지 없음)';
  return s.structured?.headline ?? s.summary ?? (s.closed ? '요약 없음' : '세션 진행 중 · 끝나면 요약이 붙어요');
}

function RecordsPanel({
  records,
  now,
  members,
  onMore,
}: {
  records: HomeRecordRow[];
  now: Date;
  /** 나간 팀원까지('나간 팀원' 표시용) */
  members: MemberInfo[];
  onMore: () => void;
}) {
  const [filter, setFilter] = useState<RecordFilter>('all');
  const [open, setOpen] = useState<string | null>(null);
  const shown = useMemo(
    () =>
      records.filter((r) =>
        filter === 'all' ? true : filter === 'ai' ? !r.session.commit : filter === 'human' ? !!r.session.commit : isWarn(r),
      ),
    [records, filter],
  );
  const days: { label: string; rows: HomeRecordRow[] }[] = [];
  for (const r of shown) {
    const label = dayLabel(r.session.lastEventAt, now);
    const last = days[days.length - 1];
    if (last && last.label === label) last.rows.push(r);
    else days.push({ label, rows: [r] });
  }
  return (
    <Panel
      id="home-records-h"
      title="팀 기록"
      side={
        <div role="group" aria-label="기록 거르기" className="flex flex-wrap gap-1">
          {FILTERS.map((f) => (
            <button
              key={f.id}
              type="button"
              aria-pressed={filter === f.id}
              onClick={() => setFilter(f.id)}
              className={cn(
                'rounded-full border border-border bg-card px-2.5 py-0.5 text-sm text-foreground-2',
                filter === f.id && 'border-transparent bg-primary text-primary-foreground',
              )}
            >
              {f.label}
            </button>
          ))}
        </div>
      }
    >
      {days.length === 0 ? (
        <EmptyState className="m-3">
          {records.length === 0 ? '아직 팀 기록이 없어요. 팀원이 AI 세션을 끝내거나 커밋하면 여기에 쌓여요.' : '이 거르기에 맞는 기록이 없어요.'}
        </EmptyState>
      ) : (
        <div>
          {days.map((day) => (
            <div key={day.label}>
              <div className="border-b border-border bg-muted px-3.5 py-1.5 text-sm font-semibold text-muted-foreground">{day.label}</div>
              <ul className="m-0 list-none p-0">
                {day.rows.map((r) => (
                  <RecordItem
                    key={r.session.id}
                    row={r}
                    left={isLeft(members, r.session.memberId)}
                    open={open === r.session.id}
                    onToggle={() => setOpen((o) => (o === r.session.id ? null : r.session.id))}
                  />
                ))}
              </ul>
            </div>
          ))}
        </div>
      )}
      <div className="border-t border-border px-3.5 py-2 text-right">
        <button type="button" className="text-sm text-emphasis underline-offset-2 hover:underline" onClick={onMore}>
          팀 기록에서 더 보기
        </button>
      </div>
    </Panel>
  );
}

function RecordItem({
  row,
  left = false,
  open,
  onToggle,
}: {
  row: HomeRecordRow;
  /** 나간 팀원의 기록이면 이름 뒤에 '(나간 팀원)' */
  left?: boolean;
  open: boolean;
  onToggle: () => void;
}) {
  const s = row.session;
  const tag = recordTag(row);
  const detailId = `rec-${s.id}`;
  const who = left ? `${s.memberName}(나간 팀원)` : s.memberName;
  const sub = s.commit
    ? [who, '직접 커밋', `파일 ${s.changedFiles.length}개`]
    : [who, `파일 ${s.changedFiles.length}개`];
  const st = s.structured;
  const fields: [string, ReactNode][] = [];
  if (st?.done?.length) fields.push(['한 일', st.done.join(' / ')]);
  if (st?.decisions?.length) fields.push(['결정과 이유', st.decisions.join(' / ')]);
  if (st?.headsUp?.length) fields.push(['팀원이 알아야 할 것', st.headsUp.join(' / ')]);
  if (st?.remaining?.length) fields.push(['남은 일', st.remaining.join(' / ')]);
  if (s.commit) fields.push(['커밋', <span className="font-mono">{`${s.commit.message ?? ''} · ${s.commit.hash}`}</span>]);
  if (s.archCheck?.result === 'failed' && s.archCheck.summary) fields.push(['막힌 점', s.archCheck.summary]);
  if (s.testsPassed + s.testsFailed > 0) fields.push(['테스트', `통과 ${s.testsPassed} · 실패 ${s.testsFailed}`]);
  if (s.changedFiles.length) {
    const extra = s.changedFiles.length > 3 ? ` 외 ${s.changedFiles.length - 3}` : '';
    fields.push([
      '바뀐 파일',
      <span className="flex flex-wrap items-center gap-x-2 gap-y-0.5">
        {s.changedFiles.slice(0, 3).map((f) => (
          <FileChip key={f} path={f}>
            {baseName(f)}
          </FileChip>
        ))}
        {extra && <span className="text-muted-foreground">{extra.trim()}</span>}
      </span>,
    ]);
  }
  if (!st && s.summary && !s.commit) fields.unshift(['요약', s.summary]);
  return (
    <li className="border-b border-border last:border-b-0">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={detailId}
        onClick={onToggle}
        className="grid w-full cursor-pointer grid-cols-[2.75rem_1.375rem_minmax(0,1fr)_auto] items-center gap-2.5 px-3.5 py-2.5 text-left hover:bg-accent focus-visible:outline-offset-[-2px] sm:grid-cols-[3.375rem_1.375rem_minmax(0,1fr)_auto_auto]"
      >
        <time className="font-mono text-sm text-muted-foreground" dateTime={s.lastEventAt}>
          {/* 다른 팀원 기록은 날짜만 온다. 날짜는 위 묶음 제목에 있어 비워 둔다. */}
          {isDayOnly(s.lastEventAt) ? '' : clock(s.lastEventAt)}
        </time>
        <Avatar name={s.memberName} size="sm" />
        <span className="min-w-0">
          <span className="block truncate font-medium">
            {row.card && <span className="font-mono text-muted-foreground">#{row.card.number} </span>}
            {recordTitle(row)}
          </span>
          <span className="block truncate text-sm text-muted-foreground">{sub.join(' · ')}</span>
        </span>
        {/* 좁은 화면에서는 아이콘만 보이고 글자는 낭독기에만 남긴다(상태를 잃지 않게). */}
        <Tag tone={tag.tone} icon={tag.icon} compact>
          {tag.label}
        </Tag>
        <ChevronRight aria-hidden="true" className={cn('hidden size-3.5 text-muted-foreground transition-transform sm:block', open && 'rotate-90')} />
      </button>
      {open && (
        <div id={detailId} className="px-3.5 pb-3 text-sm text-foreground-2 sm:pl-[6.5rem]">
          {fields.length === 0 ? (
            <p className="m-0 text-muted-foreground">정해진 칸 요약이 아직 없어요.</p>
          ) : (
            <dl className="m-0 grid grid-cols-[5.5rem_minmax(0,1fr)] gap-x-2.5 gap-y-1 sm:grid-cols-[7rem_minmax(0,1fr)]">
              {fields.map(([k, v]) => (
                <div key={k} className="contents">
                  <dt className="text-muted-foreground">{k}</dt>
                  <dd className="m-0 min-w-0 break-words">{v}</dd>
                </div>
              ))}
            </dl>
          )}
        </div>
      )}
    </li>
  );
}
