import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { ArrowLeft, ArrowRight, Bot, CalendarDays, FolderTree, User } from 'lucide-react';
import { api, ApiError } from '../api';
import { agentLabel } from '../format';
import type { CardStatusApi, MeResponse, MemberInfo, WorkCard } from '../types';
import { CARD_STATUS_STYLES, StatusBadge, type CardStatus } from './StatusBadge';
import { EmptyState, ErrorAlert, Mono } from './common';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { cn } from '@/lib/utils';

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
  members: MemberInfo[];
}

/** 계획판: 작업 카드를 만들고 할 일 → 진행 중 → 리뷰 중 → 완료로 옮긴다. */
export function PlanBoardTab({ me, accessKey, members }: PlanBoardTabProps) {
  const [cards, setCards] = useState<WorkCard[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [title, setTitle] = useState('');
  const [assigneeId, setAssigneeId] = useState('');
  const [dueDate, setDueDate] = useState('');
  const [scope, setScope] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [busyCardId, setBusyCardId] = useState<string | null>(null);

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
          assigneeId: assigneeId || null,
          dueDate: dueDate || null,
          fileScope: scope.split(/[\n,]/).map((p) => p.trim()).filter(Boolean),
        },
        accessKey,
      );
      setCards((prev) => [...prev, created]);
      setTitle('');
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

  return (
    <>
      <header className="flex flex-col gap-1">
        <h1 className="text-xl font-semibold">계획판</h1>
        <p className="text-sm text-muted-foreground">
          작업 카드를 만들고 상태를 옮깁니다. 진행 중 카드에는 담당자와 그 팀원의 AI 세션이 보입니다.
        </p>
      </header>

      <Card size="sm">
        <CardHeader>
          <CardTitle>새 작업 카드</CardTitle>
          <CardDescription>건드릴 파일 범위는 줄바꿈이나 쉼표로 나눈 경로 패턴입니다(예: auth/**).</CardDescription>
        </CardHeader>
        <CardContent>
          <form onSubmit={handleCreate} className="grid gap-3 md:grid-cols-[2fr_1fr_1fr]">
            <div className="flex flex-col gap-1.5 md:col-span-3">
              <Label htmlFor="card-title">카드 제목</Label>
              <Input id="card-title" value={title} maxLength={200} onChange={(e) => setTitle(e.target.value)} />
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
              <select
                id="card-assignee"
                value={assigneeId}
                onChange={(e) => setAssigneeId(e.target.value)}
                className={SELECT_CLASS}
              >
                <option value="">담당자 없음</option>
                {members.map((m) => (
                  <option key={m.id} value={m.id}>
                    {m.name} · {agentLabel(m.agent)}
                  </option>
                ))}
              </select>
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

      {error && <ErrorAlert>{error}</ErrorAlert>}

      {loading ? (
        <EmptyState>계획판을 불러오는 중입니다…</EmptyState>
      ) : (
        <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-4">
          {COLUMNS.map((col, index) => {
            const inColumn = cards.filter((c) => c.status === col.api);
            return (
              <section
                key={col.api}
                aria-label={CARD_STATUS_STYLES[col.ui].label}
                className="flex flex-col gap-2 rounded-lg bg-muted/50 p-2"
              >
                <div className="flex items-center justify-between px-1">
                  <StatusBadge status={col.ui} />
                  <span className="text-xs text-muted-foreground">{inColumn.length}</span>
                </div>
                {inColumn.length === 0 && <p className="px-1 py-3 text-xs text-muted-foreground">카드 없음</p>}
                {inColumn.map((card) => (
                  <BoardCard
                    key={card.id}
                    card={card}
                    prev={COLUMNS[index - 1]?.api}
                    next={COLUMNS[index + 1]?.api}
                    busy={busyCardId === card.id}
                    onMove={(s) => handleMove(card, s)}
                  />
                ))}
              </section>
            );
          })}
        </div>
      )}
    </>
  );
}

const LABEL_BY_API: Record<CardStatusApi, string> = {
  TODO: CARD_STATUS_STYLES.todo.label,
  IN_PROGRESS: CARD_STATUS_STYLES['in-progress'].label,
  IN_REVIEW: CARD_STATUS_STYLES['in-review'].label,
  DONE: CARD_STATUS_STYLES.done.label,
};

interface BoardCardProps {
  card: WorkCard;
  prev?: CardStatusApi;
  next?: CardStatusApi;
  busy: boolean;
  onMove: (status: CardStatusApi) => void;
}

function BoardCard({ card, prev, next, busy, onMove }: BoardCardProps) {
  const session = card.assignee?.session;
  return (
    <article aria-label={card.title} className="flex flex-col gap-2 rounded-md border bg-card p-2.5 text-card-foreground">
      <h3 className="text-sm font-medium">{card.title}</h3>
      <dl className="flex flex-col gap-1 text-xs text-muted-foreground">
        <div className="flex items-center gap-1.5">
          <User aria-hidden="true" className="size-3" />
          <dt className="sr-only">담당자</dt>
          <dd>{card.assignee ? card.assignee.name : '담당자 없음'}</dd>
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
                <Mono key={p} className="text-xs">
                  {p}
                </Mono>
              ))}
            </dd>
          </div>
        )}
        {card.status === 'IN_PROGRESS' && card.assignee && (
          <div className="flex items-center gap-1.5">
            <Bot aria-hidden="true" className="size-3" />
            <dt className="sr-only">AI 세션</dt>
            <dd>
              {agentLabel(card.assignee.agent)} ·{' '}
              {session ? (session.active ? 'AI 세션 진행 중' : 'AI 세션 끝남') : 'AI 세션 기록 없음'}
            </dd>
          </div>
        )}
      </dl>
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
    </article>
  );
}
