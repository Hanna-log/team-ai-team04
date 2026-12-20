import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from 'react';
import {
  ArrowLeft,
  ArrowRight,
  Bot,
  CalendarDays,
  ChevronDown,
  ChevronRight,
  Check,
  CircleCheck,
  CircleDot,
  Copy,
  FolderTree,
  Pencil,
  RefreshCw,
  User,
  GitBranch,
  GitCommitHorizontal,
  Trash2,
} from 'lucide-react';
import { api, ApiError, EVERYONE } from '../api';
import { formatActivityTime, formatShortTime } from '../format';
import type { CardActivity, CardHandoff, CardOverlap, CardStatusApi, MeResponse, MemberInfo, WorkCard } from '../types';
import { CARD_STATUS_STYLES, StatusBadge, type CardStatus } from './StatusBadge';
import { EmptyState, ErrorAlert, HelpLink, LeftBadge, Mono, isLeftName } from './common';
import { SignalNotice } from './SignalNotice';
import { FileChip } from './FileChip';
import { ArchCheckBadge } from './ArchCheckBadge';
import { SessionSummary } from './SessionSummary';
import { EditableSessionSummary } from './SummaryEditor';
import { GitHubIssuePicker } from './GitHubIssuePicker';
import { CardThreadPanel } from './CardThreadPanel';
import { AppSelect } from '@/components/ui/app-select';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { cn } from '@/lib/utils';
import { groupByAssignee, isEveryone, isIdleIssue, matchesWho, NOBODY, type AssigneeGroup } from '../issueCards';

const COLUMNS: readonly { api: CardStatusApi; ui: CardStatus }[] = [
  { api: 'TODO', ui: 'todo' },
  { api: 'IN_PROGRESS', ui: 'in-progress' },
  { api: 'IN_REVIEW', ui: 'in-review' },
  { api: 'DONE', ui: 'done' },
];

const SELECT_CLASS =
  'h-8 w-full rounded-lg border border-input bg-transparent px-2.5 text-base outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 dark:bg-input/30';

interface PlanBoardTabProps {
  me: MeResponse;
  accessKey: string;
  /** 나간 팀원까지(지난 기록의 '나간 팀원' 표시용) */
  members: MemberInfo[];
  /** 지금 팀원만(서버가 거른 담당자·@부르기 후보). 없으면 `members`에서 나간 팀원을 뺀다. */
  currentMembers?: MemberInfo[];
  onOpenSession?: (sessionPk: string) => void;
  /** 이 번호의 카드 대화를 열어 둔다(홈 화면의 답장·받기). 없으면 `?card=` 링크를 따른다. */
  focusCardNumber?: number | null;
  /** 값이 바뀔 때마다 새 카드 제목 칸으로 포커스를 옮긴다(⌘K·`C` 단축키의 새 카드). */
  createRequest?: number;
}

/** 계획판: 작업 카드를 만들고 할 일 → 진행 중 → 리뷰 중 → 완료로 옮긴다. */
export function PlanBoardTab({
  me,
  accessKey,
  members,
  currentMembers,
  onOpenSession,
  focusCardNumber,
  createRequest,
}: PlanBoardTabProps) {
  const current = currentMembers ?? members.filter((m) => !m.removedAt);
  const [cards, setCards] = useState<WorkCard[]>([]);
  const [focusCard] = useState<number | null>(() => {
    if (focusCardNumber) return focusCardNumber;
    const raw = typeof window === 'undefined' ? null : new URLSearchParams(window.location.search).get('card');
    const n = raw ? Number(raw) : NaN;
    return Number.isInteger(n) && n > 0 ? n : null;
  });
  useEffect(() => {
    if (!createRequest) return;
    const input = document.getElementById('card-title');
    input?.focus();
    input?.scrollIntoView?.({ block: 'center' });
  }, [createRequest]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [focusMissing, setFocusMissing] = useState(false);
  // 홈의 답장·받기, 알림 링크(?card=N)로 연 카드: 처음 불러온 뒤 한 번만 그 카드로 스크롤하고 키보드 포커스를 옮긴다.
  // 좁은 화면에서는 열이 세로로 쌓여 완료 열 카드가 한참 아래에 있다.
  useEffect(() => {
    if (loading || focusCard === null) return;
    const el = document.querySelector<HTMLElement>(`[data-card-number="${focusCard}"]`);
    if (!el) {
      setFocusMissing(true);
      return;
    }
    el.scrollIntoView?.({ block: 'start' });
    el.focus({ preventScroll: true });
  }, [loading, focusCard]);
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [assigneeId, setAssigneeId] = useState('');
  const [dueDate, setDueDate] = useState('');
  const [scope, setScope] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [search, setSearch] = useState('');
  const [who, setWho] = useState('');
  // 제목 목록에서 펼친 카드. 담당자를 바꿔 다른 묶음으로 옮겨져도 펼친 채로 둔다.
  const [opened, setOpened] = useState<readonly string[]>([]);
  const toggleOpened = (cardId: string) =>
    setOpened((prev) => (prev.includes(cardId) ? prev.filter((id) => id !== cardId) : [...prev, cardId]));
  const [syncing, setSyncing] = useState(false);
  const [syncNotice, setSyncNotice] = useState<string | null>(null);
  // 방금 이슈를 연결한 카드는 접지 않는다(눈앞에서 사라지지 않게).
  const [justConnected, setJustConnected] = useState<readonly string[]>([]);
  const [busyCardId, setBusyCardId] = useState<string | null>(null);
  const [copiedCardId, setCopiedCardId] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setCards(await api.listCards(me.team.id, accessKey));
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '계획판을 불러오지 못했습니다.');
    } finally {
      setLoading(false);
    }
  }, [me.team.id, accessKey]);

  useEffect(() => {
    void load();
  }, [load]);

  // GitHub 이슈 카드의 "브랜치 이름 복사"에 저장소가 실제로 만든 브랜치 이름을 쓰려고 한 번 읽는다. 못 읽으면 예시 이름을 쓴다.
  const [issueBranches, setIssueBranches] = useState<Record<string, string[]>>({});
  const hasIssueCards = cards.some((c) => c.githubIssue);
  useEffect(() => {
    if (!hasIssueCards) return;
    let alive = true;
    api.githubBranches(me.team.id, accessKey).then(
      (found) => { if (alive && found && typeof found === 'object') setIssueBranches(found); },
      () => { /* 브랜치 이름은 없어도 계획판은 그대로 쓴다 */ },
    );
    return () => { alive = false; };
  }, [hasIssueCards, me.team.id, accessKey]);

  async function handleCreate(e: FormEvent) {
    e.preventDefault();
    if (!title.trim()) {
      setError('카드 제목을 입력해 주세요.');
      return;
    }
    setSubmitting(true);
    try {
      const created = await api.createCard(
        me.team.id,
        {
          title: title.trim(),
          description: description.trim() || null,
          assigneeId: assigneeId || null,
          dueDate: dueDate || null,
          fileScope: scope.split(/[\n,]/).map((p) => p.trim()).filter(Boolean),
        },
        accessKey,
      );
      setCards((prev) => [...prev, created]);
      setTitle('');
      setDescription('');
      setAssigneeId('');
      setDueDate('');
      setScope('');
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '카드를 만들지 못했습니다.');
    } finally {
      setSubmitting(false);
    }
  }

  async function handleMove(card: WorkCard, status: CardStatusApi) {
    setBusyCardId(card.id);
    try {
      const moved = await api.moveCard(card.id, status, accessKey);
      setCards((prev) => prev.map((c) => (c.id === moved.id ? moved : c)));
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '카드를 옮기지 못했습니다.');
    } finally {
      setBusyCardId(null);
    }
  }

  async function handleEdit(card: WorkCard, title: string, description: string | null): Promise<boolean> {
    setBusyCardId(card.id);
    try {
      const edited = await api.editCard(card.id, { title, description }, accessKey);
      setCards((prev) => prev.map((c) => (c.id === edited.id ? edited : c)));
      setError(null);
      return true;
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '카드를 고치지 못했습니다.');
      return false;
    } finally {
      setBusyCardId(null);
    }
  }

  async function handleDelete(card: WorkCard) {
    setBusyCardId(card.id);
    try {
      await api.deleteCard(card.id, accessKey);
      setCards((prev) => prev.filter((c) => c.id !== card.id));
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '카드를 지우지 못했습니다.');
    } finally {
      setBusyCardId(null);
    }
  }

  async function handleCancelImport(card: WorkCard) {
    setBusyCardId(card.id);
    try {
      await api.cancelGitHubImport(me.team.id, [card.id], accessKey);
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '가져오기를 취소하지 못했습니다.');
    } finally {
      setBusyCardId(null);
    }
  }

  async function handleAssign(card: WorkCard, assigneeId: string | null) {
    setBusyCardId(card.id);
    try {
      const updated = card.githubIssue
        ? (await api.assignGitHubCards(me.team.id, [card.id], assigneeId, accessKey))[0]
        : await api.assignCard(card.id, assigneeId, accessKey);
      setCards((prev) => prev.map((c) => (c.id === updated.id ? updated : c)));
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '담당자를 바꾸지 못했습니다.');
    } finally {
      setBusyCardId(null);
    }
  }

  function upsertCard(updated: WorkCard) {
    setCards((prev) => prev.some((card) => card.id === updated.id)
      ? prev.map((card) => card.id === updated.id ? updated : card)
      : [...prev, updated]);
  }

  async function handleGitHubChange(cardId: string, action: 'refresh' | 'disconnect') {
    setBusyCardId(cardId);
    setError(null);
    try {
      const updated = action === 'refresh'
        ? await api.refreshGitHubIssue(cardId, accessKey)
        : await api.disconnectGitHubIssue(cardId, accessKey);
      upsertCard(updated);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'GitHub 이슈 연결 정보를 변경하지 못했습니다.');
    } finally {
      setBusyCardId(null);
    }
  }

  async function handleSync() {
    setSyncing(true);
    setSyncNotice(null);
    setError(null);
    try {
      const r = await api.syncGitHubIssues(me.team.id, accessKey);
      await load();
      setSyncNotice(r.added + r.updated + r.removed === 0
        ? '이미 최신이에요.'
        : `새 카드 ${r.added}개, 바뀐 카드 ${r.updated}개, 지운 카드 ${r.removed}개를 반영했어요.`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'GitHub 이슈를 가져오지 못했습니다.');
    } finally {
      setSyncing(false);
    }
  }

  async function handleCopyStartCommand(cardId: string, command: string) {
    try {
      await navigator.clipboard.writeText(command);
      setCopiedCardId(cardId);
      setTimeout(() => setCopiedCardId((prev) => (prev === cardId ? null : prev)), 1800);
    } catch {
      setCopiedCardId(null);
    }
  }

  const filtering = search.trim() !== '' || who !== '';
  const visible = filtering ? cards.filter((c) => matchesSearch(c, search) && matchesWho(c, who, current)) : cards;

  return (
    <>
      <header className="flex flex-col gap-1">
        <h1 className="text-xl font-semibold">계획판</h1>
        <p className="text-sm text-muted-foreground">
          <HelpLink doc="plan-board">계획판 도움말</HelpLink>
        </p>
      </header>

      <Card size="sm">
        <CardHeader>
          <CardTitle>새 작업 카드</CardTitle>
          <CardDescription>파일 범위는 줄마다 하나(예: auth/**)</CardDescription>
        </CardHeader>
        <CardContent>
          <form onSubmit={handleCreate} className="grid gap-3 md:grid-cols-[2fr_1fr_1fr]">
            <div className="flex flex-col gap-1.5 md:col-span-3">
              <Label htmlFor="card-title">카드 제목</Label>
              <Input id="card-title" value={title} maxLength={200} onChange={(e) => setTitle(e.target.value)} />
            </div>
            <div className="flex flex-col gap-1.5 md:col-span-3">
              <Label htmlFor="card-description">설명</Label>
              <textarea
                id="card-description"
                rows={2}
                maxLength={4000}
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="이번 카드에서 달성할 목표와 완료 기준"
                className={cn(SELECT_CLASS, 'h-auto py-1.5 text-sm')}
              />
            </div>
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="card-scope">건드릴 파일 범위</Label>
              <textarea
                id="card-scope"
                rows={2}
                value={scope}
                onChange={(e) => setScope(e.target.value)}
                placeholder="auth/**"
                className={cn(SELECT_CLASS, 'h-auto py-1.5 font-mono text-sm')}
              />
            </div>
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="card-assignee">담당자</Label>
              <AppSelect
                id="card-assignee"
                value={assigneeId}
                onValueChange={setAssigneeId}
                options={[{ value: '', label: '담당자 없음' }, ...current.map((m) => ({ value: m.id, label: m.name }))]}
              />
            </div>
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="card-due">마감일</Label>
              <Input id="card-due" type="date" value={dueDate} onChange={(e) => setDueDate(e.target.value)} />
            </div>
            <div className="md:col-span-3">
              <Button type="submit" disabled={submitting}>
                카드 만들기
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>

      <GitHubIssuePicker key={me.team.id} teamId={me.team.id} accessKey={accessKey} cards={cards}
        onConnected={(card) => { setJustConnected((prev) => [...prev, card.id]); upsertCard(card); }} onImported={load} myMemberId={me.member?.id} members={current}
        onAssigned={(updated) => updated.forEach(upsertCard)} />

      {error && <ErrorAlert>{error}</ErrorAlert>}
      {focusMissing && (
        <p role="status" className="text-sm text-muted-foreground">
          카드 #{focusCard}을(를) 계획판에서 찾지 못했습니다. 지워졌을 수 있습니다.
        </p>
      )}

      <div role="search" aria-label="카드 찾기" className="flex flex-wrap items-center gap-2">
        <Input
          type="search"
          aria-label="카드 검색"
          placeholder="제목이나 번호로 찾기"
          className="w-full sm:w-64"
          value={search}
          maxLength={200}
          onChange={(e) => setSearch(e.target.value)}
        />
        <AppSelect
          aria-label="담당자별 보기"
          className="w-auto min-w-36"
          value={who}
          onValueChange={setWho}
          options={[
            { value: '', label: '모든 담당자' },
            ...(me.member ? [{ value: me.member.id, label: '내 담당' }] : []),
            ...current.filter((m) => m.id !== me.member?.id).map((m) => ({ value: m.id, label: m.name })),
            { value: EVERYONE, label: '공통' },
            { value: NOBODY, label: '담당자 없음' },
          ]}
        />
        {filtering && (
          <>
            <span role="status" className="text-sm text-muted-foreground">{visible.length}개</span>
            <Button type="button" variant="ghost" size="sm" onClick={() => { setSearch(''); setWho(''); }}>
              모두 보기
            </Button>
          </>
        )}
        <Button type="button" variant="outline" size="sm" className="sm:ml-auto" disabled={syncing} onClick={() => void handleSync()}>
          <RefreshCw aria-hidden="true" className={cn(syncing && 'animate-spin')} />
          {syncing ? '가져오는 중…' : '최신 이슈 가져오기'}
        </Button>
        {syncNotice && <p role="status" className="w-full text-sm text-muted-foreground">{syncNotice}</p>}
      </div>

      {loading ? (
        <EmptyState>계획판을 불러오는 중입니다…</EmptyState>
      ) : (
        <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-4">
          {COLUMNS.map((col, index) => {
            const inColumn = visible.filter((c) => c.status === col.api);
            const isFocused = (c: WorkCard) => focusCard !== null && c.number === focusCard;
            const folded = inColumn.filter((c) => !isFocused(c) && !justConnected.includes(c.id) && (c.status === 'DONE' || isIdleIssue(c)));
            const full = inColumn.filter((c) => !folded.includes(c));
            // 할 일은 만든 순서, 완료는 최근에 끝난 순서.
            const titled = col.api === 'DONE' ? [...folded].sort((a, b) => b.updatedAt.localeCompare(a.updatedAt)) : folded;
            // 개인 키로 들어오면 어느 칸이든 내 카드와 내 묶음이 맨 위에 온다. 팀 키는 정해 둔 팀원 순서 그대로다.
            const myId = me.member?.id;
            const isMine = (c: WorkCard) => myId !== undefined && matchesWho(c, myId, current);
            // 할 일과 완료는 내 카드가 없어도 내 이름을 맨 위에 둔다. 찾는 중에는 찾은 것만 보인다.
            const showMine = !filtering && (col.api === 'TODO' || col.api === 'DONE');
            const groups = groupByAssignee(titled, current, myId).filter((g) => g.cards.length > 0 || showMine);
            const renderCard = (card: WorkCard) => (
          <BoardCard
            key={card.id}
            card={card}
            prev={card.githubIssue ? undefined : COLUMNS[index - 1]?.api}
            next={card.githubIssue ? undefined : COLUMNS[index + 1]?.api}
            onGitHubChange={(action) => handleGitHubChange(card.id, action)}
            busy={busyCardId === card.id}
            copiedKey={copiedCardId}
            onMove={(s) => handleMove(card, s)}
            members={members}
            currentMembers={current}
            onAssign={(id) => handleAssign(card, id)}
            onCopyCommand={handleCopyStartCommand}
            onOpenSession={onOpenSession}
            accessKey={accessKey}
            canComment={me.kind === 'MEMBER'}
            focused={focusCard !== null && card.number === focusCard}
            myMemberId={me.member?.id ?? null}
            canDelete={me.kind === 'TEAM' || (Boolean(me.member?.id) && card.createdBy === me.member?.id)}
            onEdit={(title, description) => handleEdit(card, title, description)}
            onDelete={() => handleDelete(card)}
            onCancelImport={isIdleIssue(card) ? () => handleCancelImport(card) : undefined}
            issueBranch={card.githubIssue ? issueBranches[String(card.githubIssue.number)]?.[0] : undefined}
          />
            );
            const renderGroup = (group: AssigneeGroup) => (
              <section key={group.key} aria-label={`${CARD_STATUS_STYLES[col.ui].label} · ${group.label}`} className="flex min-w-0 flex-col gap-1 not-first:mt-2">
                <h3 className="flex items-center justify-between rounded-md bg-foreground/10 px-2 py-1 text-sm font-semibold">
                  {group.label}
                  <span className="text-xs font-normal text-muted-foreground">{group.cards.length}</span>
                </h3>
                {group.cards.length === 0 && <p className="px-1 py-1 text-xs text-muted-foreground">카드 없음</p>}
                <TitleList cards={group.cards} opened={opened} onToggle={toggleOpened} renderCard={renderCard} />
              </section>
            );
            return (
              <section
                key={col.api}
                aria-label={CARD_STATUS_STYLES[col.ui].label}
                className="flex min-w-0 flex-col gap-2 rounded-lg bg-muted/50 p-2"
              >
                <div className="flex items-center justify-between px-1">
                  <StatusBadge status={col.ui} />
                  <span className="text-xs text-muted-foreground">{inColumn.length}</span>
                </div>
                {inColumn.length === 0 && groups.length === 0 && <p className="px-1 py-3 text-xs text-muted-foreground">카드 없음</p>}
                {full.filter(isMine).map(renderCard)}
                {groups.filter((g) => g.key === myId).map(renderGroup)}
                {full.filter((c) => !isMine(c)).map(renderCard)}
                {groups.filter((g) => g.key !== myId).map(renderGroup)}
              </section>
            );
          })}
        </div>
      )}
    </>
  );
}

/** 제목만 한 줄씩 보이고, 제목을 누르면 그 카드만 펼쳐진다. */
function TitleList({ cards, opened, onToggle, renderCard }: {
  cards: WorkCard[];
  opened: readonly string[];
  onToggle: (cardId: string) => void;
  renderCard: (card: WorkCard) => ReactNode;
}) {
  return (
    <ul className="flex flex-col gap-1">
      {cards.map((card) => {
        const open = opened.includes(card.id);
        return (
          <li key={card.id} className="flex min-w-0 flex-col gap-1">
            <button
              type="button"
              aria-expanded={open}
              onClick={() => onToggle(card.id)}
              className="flex min-w-0 items-center gap-1 rounded-md border bg-card px-2 py-1.5 text-left text-sm text-card-foreground outline-none hover:bg-muted focus-visible:ring-3 focus-visible:ring-ring/50"
            >
              {open ? <ChevronDown aria-hidden="true" className="size-4 shrink-0" /> : <ChevronRight aria-hidden="true" className="size-4 shrink-0" />}
              {card.number ? <span className="shrink-0 font-mono text-muted-foreground">#{card.number}</span> : null}
              <span className="truncate" title={card.title}>{card.title}</span>
            </button>
            {open && renderCard(card)}
          </li>
        );
      })}
    </ul>
  );
}

/** 제목에 검색어가 있거나, 검색어가 카드 번호·이슈 번호와 같으면 맞는다(#는 있어도 없어도 된다). */
function matchesSearch(card: WorkCard, search: string): boolean {
  const q = search.trim().toLowerCase();
  if (!q) return true;
  const number = q.replace(/^#/, '');
  return card.title.toLowerCase().includes(q) || String(card.number) === number || String(card.githubIssue?.number) === number;
}

const LABEL_BY_API: Record<CardStatusApi, string> = {
  TODO: CARD_STATUS_STYLES.todo.label,
  IN_PROGRESS: CARD_STATUS_STYLES['in-progress'].label,
  IN_REVIEW: CARD_STATUS_STYLES['in-review'].label,
  DONE: CARD_STATUS_STYLES.done.label,
};

function overlapLabel(o: CardOverlap): string {
  if (o.humanWork) return `겹침 · ${o.withMemberName}(직접 작업)`;
  return o.withCardTitle ? `겹침 · ${o.withMemberName}의 ${o.withCardTitle}` : `겹침 · ${o.withMemberName}의 세션`;
}

function activityText(a: CardActivity, members: MemberInfo[]): string {
  const label = (name: string | null | undefined) => (name && isLeftName(members, name) ? `${name}(나간 팀원)` : name);
  if (a.kind === 'ASSIGNEE_CHANGED') {
    return `${a.memberName ?? '팀 키'} · 담당자 변경 ${label(a.fromMemberName) ?? '(없음)'} → ${label(a.toMemberName) ?? '(없음)'}`;
  }
  const other = a.withCardTitle
    ? `${a.withMemberName ?? '(알 수 없음)'}의 ${a.withCardTitle}`
    : `${a.withMemberName ?? '(알 수 없음)'}의 작업`;
  return `${a.memberName} · 겹침 경고 뒤 계속 고침 (상대: ${other})`;
}

function HandoffPanel({ cardId, handoff }: { cardId: string; handoff: CardHandoff }) {
  const [open, setOpen] = useState(false);
  const panelId = `handoff-${cardId}`;
  return (
    <section className="flex flex-col gap-1 border-t pt-1.5 text-xs">
      <Button
        type="button"
        variant="ghost"
        size="xs"
        className="self-start"
        aria-expanded={open}
        aria-controls={panelId}
        onClick={() => setOpen((v) => !v)}
      >
        {open ? <ChevronDown aria-hidden="true" /> : <ChevronRight aria-hidden="true" />}
        인수인계 · 이전 세션 {handoff.sessions.length}개
      </Button>
      {open && (
        <div id={panelId} role="region" aria-label="인수인계" className="flex flex-col gap-2">
          <div className="flex flex-col gap-0.5">
            <h4 className="font-medium text-muted-foreground">남은 일(카드 설명)</h4>
            <p className="whitespace-pre-wrap">{handoff.remaining ?? '(없음)'}</p>
          </div>
          <div className="flex flex-col gap-0.5">
            <h4 className="font-medium text-muted-foreground">이전 담당자 세션</h4>
            <ul className="flex flex-col gap-1.5">
              {handoff.sessions.map((s) => (
                <li key={s.sessionId} className="flex flex-col gap-0.5">
                  <span className="text-muted-foreground">
                    <time dateTime={s.lastEventAt} className="font-mono">
                      {formatActivityTime(s.lastEventAt)}
                    </time>{' '}
                    · {s.memberName}
                    {s.commit ? ' · 직접 작업' : ''}
                  </span>
                  {s.commit ? (
                    <span className="flex flex-col gap-0.5">
                      <span>
                        <Mono className="text-xs">{s.commit.hash}</Mono> {s.commit.message ?? '(메시지 없음)'}
                      </span>
                      {s.changedFiles.length > 0 && (
                        <span className="flex flex-wrap gap-1">
                          {s.changedFiles.map((f) => (
                            <Mono key={f} className="text-xs">
                              {f}
                            </Mono>
                          ))}
                        </span>
                      )}
                    </span>
                  ) : (
                    <SessionSummary
                      handoff
                      className="text-xs"
                      structured={s.structured}
                      summary={s.summary}
                      emptyText="(요약 없음)"
                    />
                  )}
                </li>
              ))}
            </ul>
          </div>
          <div className="flex flex-col gap-0.5">
            <h4 className="font-medium text-muted-foreground">바뀐 파일</h4>
            <span className="flex flex-wrap gap-1">
              {handoff.changedFiles.length === 0 && <span>(없음)</span>}
              {handoff.changedFiles.map((f) => (
                <FileChip key={f} path={f} className="text-xs" />
              ))}
              {handoff.truncatedFiles > 0 && <span className="text-muted-foreground">외 {handoff.truncatedFiles}개</span>}
            </span>
          </div>
        </div>
      )}
    </section>
  );
}

interface BoardCardProps {
  card: WorkCard;
  prev?: CardStatusApi;
  next?: CardStatusApi;
  busy: boolean;
  copiedKey: string | null;
  onMove: (status: CardStatusApi) => void;
  onGitHubChange: (action: 'refresh' | 'disconnect') => Promise<void>;
  members: MemberInfo[];
  /** 지금 팀원만(담당자·@부르기 후보) */
  currentMembers: MemberInfo[];
  onAssign: (assigneeId: string | null) => void;
  onCopyCommand: (cardId: string, command: string) => void;
  onOpenSession?: (sessionPk: string) => void;
  accessKey: string;
  /** 개인 키로 들어왔을 때만 댓글을 쓴다. */
  canComment: boolean;
  /** 알림 링크(?card=N)로 연 카드면 대화를 펼쳐 둔다. */
  focused: boolean;
  /** 개인 키로 들어온 내 팀원 ID(내 세션 요약만 고친다). */
  myMemberId: string | null;
  /** 카드를 만든 본인(개인 키)이거나 팀 키일 때만 고치기·지우기 단추를 보인다(서버도 같은 규칙으로 막는다). */
  canDelete: boolean;
  /** 제목·설명 고치기. 성공하면 true. GitHub 이슈와 연결된 카드는 제목이 이슈를 따라 고치지 않는다. */
  onEdit: (title: string, description: string | null) => Promise<boolean>;
  onDelete: () => Promise<void>;
  /** 시작 안 한 이슈 카드면 지우기 대신 가져오기를 취소한다(지우면 이슈가 열려 있는 동안 다시 생긴다). */
  onCancelImport?: () => Promise<void>;
  /** GitHub 이슈 카드면 저장소에 실제로 있는 그 이슈의 브랜치 이름(없으면 예시 이름을 만든다). */
  issueBranch?: string;
}

/** PR과 카드를 잇는 브랜치 이름 예시. 제목의 영문·숫자로 짧은 설명을 만들고, 없으면 work를 쓴다. */
export function branchName(number: number, title: string): string {
  const slug = title
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 30)
    .replace(/-+$/g, '');
  return `card-${number}-${slug || 'work'}`;
}

const ISSUE_BRANCH_TYPES = ['feat', 'fix', 'refactor', 'docs', 'chore', 'test', 'deploy'];

/**
 * GitHub 이슈 카드의 브랜치 이름 예시: {타입}/{이슈 번호}-{키워드}. 서버가 브랜치 이름의 이슈 번호로 카드를 찾으므로 card-번호가
 * 아니어도 이어진다. 타입은 이슈 제목 앞의 [Feat]·[Chore] 같은 말머리에서 읽고(없으면 feat), 키워드는 말머리를 뺀 제목의 영문·숫자로
 * 만든다(없으면 work, 40자까지).
 */
export function issueBranchName(issueNumber: number, title: string): string {
  const head = title.match(/^\s*\[([A-Za-z]+)\]/);
  const type = head && ISSUE_BRANCH_TYPES.includes(head[1].toLowerCase()) ? head[1].toLowerCase() : 'feat';
  const slug = title
    .replace(/^\s*\[[^\]]*\]\s*:?/, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 40)
    .replace(/-+$/g, '');
  return `${type}/${issueNumber}-${slug || 'work'}`;
}

function BoardCard({
  card,
  prev,
  next,
  busy,
  copiedKey,
  onMove,
  onGitHubChange,
  members,
  currentMembers,
  onAssign,
  onCopyCommand,
  onOpenSession,
  accessKey,
  canComment,
  focused,
  myMemberId,
  canDelete,
  onEdit,
  onDelete,
  onCancelImport,
  issueBranch,
}: BoardCardProps) {
  // 제목·설명 고치기 폼. 열 때 지금 값으로 채운다.
  const [editing, setEditing] = useState(false);
  const [draftTitle, setDraftTitle] = useState('');
  const [draftDescription, setDraftDescription] = useState('');
  const canEdit = canDelete && !card.githubIssue;
  const [confirmDisconnect, setConfirmDisconnect] = useState(false);
  // 지운 카드는 되돌릴 수 없어 한 번 더 묻는다.
  const [confirmDelete, setConfirmDelete] = useState(false);
  const issue = card.githubIssue;
  const everyone = issue ? isEveryone(issue.assignees, currentMembers) : false;
  const linkedSessions = card.sessions ?? [];
  const aiSessions = linkedSessions.filter((s) => !s.commit);
  const session = card.assignee?.session ?? aiSessions.find((s) => s.active) ?? aiSessions[0] ?? null;
  const startCommand = `bash .teamai/run.sh --card ${card.id}`;
  const copied = copiedKey === card.id;
  const branch = card.githubIssue ? (issueBranch ?? issueBranchName(card.githubIssue.number, card.title))
    : card.number ? branchName(card.number, card.title) : null;
  const branchKey = `${card.id}:branch`;
  const overlaps = card.overlaps ?? [];
  const activities = card.activities ?? [];

  return (
    // min-w-0: 긴 시작 명령(truncate)이 칸을 넓혀 좁은 화면에서 가로로 넘치지 않게 한다.
    // 홈의 답장·받기, 검색, 알림 링크로 연 카드는 강조 색 테두리로 표시하고 스크롤·포커스 대상(data-card-number, tabIndex)이 된다.
    <article
      aria-label={card.title}
      aria-current={focused ? 'true' : undefined}
      data-card-number={card.number ?? undefined}
      tabIndex={focused ? -1 : undefined}
      className={cn(
        'flex min-w-0 scroll-mt-28 flex-col gap-2 rounded-md border bg-card p-2.5 text-card-foreground',
        focused && 'border-ring ring-2 ring-ring outline-none',
      )}
    >
      {focused && <span className="text-xs font-medium text-emphasis">선택한 카드</span>}
      {editing ? (
        <form
          aria-label="카드 고치기"
          className="flex flex-col gap-1.5"
          onSubmit={(e) => {
            e.preventDefault();
            void onEdit(draftTitle.trim(), draftDescription.trim() || null).then((ok) => {
              if (ok) setEditing(false);
            });
          }}
        >
          <Label htmlFor={`card-edit-title-${card.id}`}>카드 제목</Label>
          <Input id={`card-edit-title-${card.id}`} value={draftTitle} maxLength={200} onChange={(e) => setDraftTitle(e.target.value)} />
          <Label htmlFor={`card-edit-description-${card.id}`}>설명</Label>
          <textarea
            id={`card-edit-description-${card.id}`}
            rows={3}
            maxLength={4000}
            value={draftDescription}
            onChange={(e) => setDraftDescription(e.target.value)}
            className={cn(SELECT_CLASS, 'h-auto py-1.5 text-sm')}
          />
          <div className="flex gap-1">
            <Button type="submit" size="xs" disabled={busy || !draftTitle.trim()}>
              저장
            </Button>
            <Button type="button" size="xs" variant="ghost" onClick={() => setEditing(false)}>
              취소
            </Button>
          </div>
        </form>
      ) : (
        <div className="flex items-start justify-between gap-1">
          <h3 className="text-sm font-medium">
            {card.number ? <span className="mr-1 inline-block shrink-0 font-mono whitespace-nowrap text-muted-foreground">#{card.number}</span> : null}
            {card.title}
          </h3>
          {canEdit && (
            <Button
              type="button"
              size="xs"
              variant="ghost"
              className="shrink-0 text-muted-foreground"
              aria-label="카드 고치기"
              disabled={busy}
              onClick={() => {
                setDraftTitle(card.title);
                setDraftDescription(card.description ?? '');
                setEditing(true);
              }}
            >
              <Pencil aria-hidden="true" />
            </Button>
          )}
        </div>
      )}
      {issue && (
        <section aria-label="연결된 GitHub 이슈" className="flex flex-col gap-1 text-xs">
          <a className="font-medium underline" href={issue.url} target="_blank" rel="noreferrer">
            GitHub 이슈 #{issue.number} · {issue.state === 'open' ? '열림' : '닫힘'}
          </a>
          <span>상태는 작업, PR, 이슈 닫힘에 맞춰 자동으로 바뀌어요. 담당자는 여기서 바꾸면 GitHub 이슈에도 반영돼요.</span>
          <div className="flex flex-wrap gap-1">
            <Button type="button" size="xs" variant="outline" disabled={busy}
              onClick={() => void onGitHubChange('refresh')}>이슈 새로고침</Button>
            <Button type="button" size="xs" variant="ghost" disabled={busy}
              onClick={() => setConfirmDisconnect(true)}>연결 해제</Button>
          </div>
          {busy && <span role="status">GitHub 연결을 처리하는 중입니다…</span>}
          {confirmDisconnect && (
            <div className="flex flex-col gap-1">
              <p>연결을 해제하면 카드의 로컬 제목, 상태와 담당자로 돌아갑니다.</p>
              <div className="flex gap-1">
                <Button type="button" size="xs" disabled={busy}
                  onClick={() => void onGitHubChange('disconnect')}>연결 해제 확인</Button>
                <Button type="button" size="xs" variant="ghost" disabled={busy}
                  onClick={() => setConfirmDisconnect(false)}>취소</Button>
              </div>
            </div>
          )}
        </section>
      )}
      {!editing && card.description && <p className="text-xs whitespace-pre-wrap text-muted-foreground">{card.description}</p>}
      {card.archCheck && <ArchCheckBadge check={card.archCheck} />}
      {overlaps.length > 0 && (
        <SignalNotice kind="overlap" label={overlapLabel(overlaps[0])}>
          <ul aria-label="겹침 기록" className="mt-1 flex flex-col gap-1.5 text-xs">
            {overlaps.map((o, i) => (
              <li key={`${o.withMemberId}-${o.withCardId ?? 'none'}-${i}`} className="flex flex-col gap-0.5">
                <span className="text-muted-foreground">
                  <time dateTime={o.detectedAt} className="font-mono">
                    {formatShortTime(o.detectedAt)}
                  </time>{' '}
                  · {o.humanWork ? `${o.withMemberName}(직접 작업)` : o.withMemberName}
                  {o.humanWork ? '' : o.withCardTitle ? ` · ${o.withCardTitle}` : ' · 카드 없는 세션'}
                </span>
                <span className="flex flex-wrap gap-1">
                  {o.files.map((f) => (
                    <Mono key={f} className="text-xs">
                      {f}
                    </Mono>
                  ))}
                </span>
              </li>
            ))}
          </ul>
        </SignalNotice>
      )}
      {activities.length > 0 && (
        <section aria-label="활동 기록" className="flex flex-col gap-1 border-t pt-1.5 text-xs">
          <h4 className="font-medium text-muted-foreground">활동 기록</h4>
          <ul className="flex flex-col gap-1.5">
            {activities.map((a, i) => (
              <li key={`${a.occurredAt}-${a.filePath}-${i}`} className="flex flex-col gap-0.5">
                <span className="text-muted-foreground">
                  <time dateTime={a.occurredAt} className="font-mono">
                    {formatShortTime(a.occurredAt)}
                  </time>{' '}
                  · {activityText(a, members)}
                </span>
                {a.filePath && <Mono className="text-xs">{a.filePath}</Mono>}
              </li>
            ))}
          </ul>
        </section>
      )}
      {card.handoff && card.handoff.sessions.length > 0 && <HandoffPanel cardId={card.id} handoff={card.handoff} />}
      <CardThreadPanel
        cardId={card.id}
        accessKey={accessKey}
        canWrite={canComment}
        members={members}
        mentionCandidates={currentMembers}
        defaultOpen={focused}
      />
      <dl className="flex flex-col gap-1 text-xs text-muted-foreground">
        <div className="flex items-center gap-1.5">
          <User aria-hidden="true" className="size-3" />
          <dt className="sr-only">담당자</dt>
          <dd className="min-w-0 flex-1">
            <AppSelect
              aria-label={`${card.title} 담당자`}
              size="sm"
              className="text-xs"
              value={everyone ? EVERYONE : (card.assignee?.memberId ?? '')}
              disabled={busy}
              onValueChange={(v) => onAssign(v || null)}
              options={issue ? [
                { value: '', label: !card.assignee && !everyone && issue.assignees.length > 0 ? `GitHub: ${issue.assignees.join(', ')}` : '담당자 없음' },
                { value: EVERYONE, label: '공통 (팀원 모두)', disabled: currentMembers.some((m) => !m.githubLogin) },
                ...currentMembers.map((m) => ({
                  value: m.id,
                  label: m.githubLogin ? m.name : `${m.name} (GitHub 아이디 없음)`,
                  disabled: !m.githubLogin,
                })),
              ] : [
                { value: '', label: '담당자 없음', disabled: card.status === 'IN_PROGRESS' },
                ...currentMembers.map((m) => ({ value: m.id, label: m.name })),
              ]}
            />
          </dd>
        </div>
        {card.dueDate && (
          <div className="flex items-center gap-1.5">
            <CalendarDays aria-hidden="true" className="size-3" />
            <dt className="sr-only">마감일</dt>
            <dd>{card.dueDate}</dd>
          </div>
        )}
        {card.fileScope.length > 0 && (
          <div className="flex items-start gap-1.5">
            <FolderTree aria-hidden="true" className="mt-0.5 size-3" />
            <dt className="sr-only">건드릴 파일 범위</dt>
            <dd className="flex flex-wrap gap-1">
              {card.fileScope.map((p) => (
                <FileChip key={p} path={p} className="text-xs" />
              ))}
            </dd>
          </div>
        )}
        {card.status === 'IN_PROGRESS' && card.assignee && (
          <div className="flex items-center gap-1.5">
            <Bot aria-hidden="true" className="size-3" />
            <dt className="sr-only">AI 세션</dt>
            <dd>
              {session ? (session.active ? 'AI 세션 진행 중' : 'AI 세션 끝남') : '연결된 AI 세션 없음'}
            </dd>
          </div>
        )}
      </dl>

      <div className="flex flex-col gap-1 rounded-md border bg-muted/60 p-1.5">
        <code className="truncate font-mono text-xs text-muted-foreground">{startCommand}</code>
        <Button
          type="button"
          size="xs"
          variant="outline"
          className="w-full"
          onClick={() => onCopyCommand(card.id, startCommand)}
        >
          {copied ? <Check aria-hidden="true" /> : <Copy aria-hidden="true" />}
          {copied ? '복사됨' : '이 카드로 세션 시작'}
        </Button>
        {branch && (
          <>
            <code className="truncate font-mono text-xs text-muted-foreground">{branch}</code>
            <Button
              type="button"
              size="xs"
              variant="outline"
              className="w-full"
              onClick={() => onCopyCommand(branchKey, branch)}
            >
              {copiedKey === branchKey ? <Check aria-hidden="true" /> : <GitBranch aria-hidden="true" />}
              {copiedKey === branchKey ? '복사됨' : '브랜치 이름 복사'}
            </Button>
          </>
        )}
      </div>

      {linkedSessions.length > 0 && (
        <div className="flex flex-col gap-1 border-t pt-2">
          <span className="text-xs font-medium text-muted-foreground">연결된 세션 ({linkedSessions.length})</span>
          <ul aria-label="연결된 세션" className="flex flex-col gap-1">
            {linkedSessions.map((s) =>
              s.commit ? (
                <li
                  key={s.id}
                  aria-label={`${s.memberName} 직접 작업`}
                  className="flex flex-col gap-1 rounded-md border border-dashed bg-background p-2 text-xs"
                >
                  <span className="flex items-center justify-between gap-1.5">
                    <Badge variant="outline">
                      <GitCommitHorizontal aria-hidden="true" />
                      직접 작업
                    </Badge>
                    <span className="font-mono text-xs whitespace-nowrap text-muted-foreground">
                      {formatActivityTime(s.lastEventAt)}
                    </span>
                  </span>
                  <span>
                    {s.memberName}
                    {isLeftName(members, s.memberName) && <LeftBadge />} · {s.commit.message ?? '(메시지 없음)'}
                  </span>
                  <span className="text-muted-foreground">
                    <Mono className="text-xs">{s.commit.hash}</Mono>
                    {s.commit.branch ? ` · ${s.commit.branch}` : ''} · 바뀐 파일 {s.changedFileCount ?? 0}개
                  </span>
                </li>
              ) : (
              <li key={s.id} className="flex flex-col gap-1 rounded-md border bg-background p-2 text-xs">
                <button
                  type="button"
                  onClick={() => onOpenSession?.(s.id)}
                  aria-label={`${s.memberName} 세션 열기`}
                  className="flex w-full items-center justify-between gap-1.5 rounded-sm text-left transition-colors hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none"
                >
                  {/* 요약이 있으면 아래 요약의 상태만 보여 준다(팀 기록 화면과 같음). */}
                  {s.structured?.status ? (
                    <span className="font-medium">{s.memberName}</span>
                  ) : (
                    <Badge variant={s.active ? 'default' : 'secondary'}>
                      {s.active ? <CircleDot aria-hidden="true" /> : <CircleCheck aria-hidden="true" />}
                      {s.active ? '진행 중' : '종료됨'}
                    </Badge>
                  )}
                  <span className="font-mono text-xs whitespace-nowrap text-muted-foreground">
                    {formatActivityTime(s.lastEventAt)}
                  </span>
                </button>
                <EditableSessionSummary
                  className="text-xs"
                  sessionPk={s.id}
                  structured={s.structured}
                  summary={s.summary}
                  canEdit={canComment && Boolean(myMemberId) && s.memberId === myMemberId}
                  accessKey={accessKey}
                  auto={{
                    cardTitle: card.title,
                    fileCount: s.changedFileCount ?? 0,
                    testsPassed: s.testsPassed ?? 0,
                    testsFailed: s.testsFailed ?? 0,
                    durationSeconds: myMemberId && s.memberId === myMemberId ? s.durationSeconds : null,
                    agent: myMemberId && s.memberId === myMemberId ? s.agent : null,
                  }}
                />
              </li>
              ),
            )}
          </ul>
        </div>
      )}

      <div className="flex justify-between gap-1">
        {prev ? (
          <Button type="button" size="xs" variant="ghost" disabled={busy} onClick={() => onMove(prev)}>
            <ArrowLeft aria-hidden="true" />
            {LABEL_BY_API[prev]}
          </Button>
        ) : (
          <span />
        )}
        {next && (
          <Button type="button" size="xs" variant="outline" disabled={busy} onClick={() => onMove(next)}>
            {LABEL_BY_API[next]}
            <ArrowRight aria-hidden="true" />
          </Button>
        )}
      </div>
      {onCancelImport ? (
        <Button type="button" size="xs" variant="ghost" className="self-end text-muted-foreground" disabled={busy} onClick={() => void onCancelImport()}>
          가져오기 취소
        </Button>
      ) : !canDelete ? null : confirmDelete ? (
        <div role="group" aria-label="카드 지우기 확인" className="flex flex-col gap-1 rounded-md border border-destructive/40 p-2 text-xs">
          <p>지우면 이 카드의 댓글·활동·리뷰 기록도 같이 지워지고 되돌릴 수 없어요. AI 세션 기록은 남고 카드 연결만 풀려요.</p>
          {issue && issue.state === 'open' && (
            <p className="text-muted-foreground">GitHub 이슈가 열려 있으면 이슈가 바뀔 때 카드가 다시 생길 수 있어요. 이슈를 닫는 쪽을 권해요.</p>
          )}
          <div className="flex gap-1">
            <Button
              type="button"
              size="xs"
              variant="destructive"
              disabled={busy}
              onClick={() => {
                setConfirmDelete(false);
                void onDelete();
              }}
            >
              지우기 확인
            </Button>
            <Button type="button" size="xs" variant="ghost" onClick={() => setConfirmDelete(false)}>
              취소
            </Button>
          </div>
        </div>
      ) : (
        <Button type="button" size="xs" variant="ghost" className="self-end text-muted-foreground" disabled={busy} onClick={() => setConfirmDelete(true)}>
          <Trash2 aria-hidden="true" />
          카드 지우기
        </Button>
      )}
    </article>
  );
}
