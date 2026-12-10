import { useId, useState, type FormEvent } from 'react';
import { ChevronDown, History, Pencil } from 'lucide-react';
import { api, ApiError } from '../api';
import { formatShortTime } from '../format';
import type { StructuredSummary, SummaryEdit, SummarySnapshot, SummaryStatus } from '../types';
import { ErrorAlert } from './common';
import { SessionSummary } from './SessionSummary';
import { announceSummaryEdit, useLiveSummary } from './summaryLive';
import { AppSelect } from '@/components/ui/app-select';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';

const TEXTAREA_CLASS =
  'min-h-14 w-full rounded-lg border border-input bg-transparent px-2.5 py-1.5 text-xs outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 dark:bg-input/30';

/** 정해진 칸 목록 이름표와 서버 개수 제한(서버가 한 번 더 자른다). */
const LISTS: { key: 'done' | 'decisions' | 'headsUp' | 'remaining'; label: string; max: number }[] = [
  { key: 'done', label: '한 일', max: 3 },
  { key: 'decisions', label: '결정과 이유', max: 2 },
  { key: 'headsUp', label: '팀원이 알아야 할 것', max: 2 },
  { key: 'remaining', label: '남은 일·막힌 점', max: 3 },
];

const STATUS_OPTIONS = [
  { value: '', label: '상태 없음' },
  { value: 'in_progress', label: '진행 중' },
  { value: 'done', label: '완료' },
  { value: 'blocked', label: '막힘' },
];

function lines(text: string): string[] {
  return text
    .split('\n')
    .map((l) => l.trim())
    .filter(Boolean);
}

/** 정해진 칸이 없던 옛 요약은 한 줄 요약 칸에서 시작한다. */
function startFrom(structured: StructuredSummary | null | undefined, summary: string | null): StructuredSummary {
  if (structured) return structured;
  return { headline: summary?.split('\n')[0]?.slice(0, 60) ?? null, status: null, done: [], decisions: [], headsUp: [], remaining: [] };
}

interface FormProps {
  initial: StructuredSummary;
  busy: boolean;
  onSave: (next: StructuredSummary) => void;
  onCancel: () => void;
}

function SummaryForm({ initial, busy, onSave, onCancel }: FormProps) {
  const headlineId = useId();
  const [headline, setHeadline] = useState(initial.headline ?? '');
  const [status, setStatus] = useState<string>(initial.status ?? '');
  const [lists, setLists] = useState(() =>
    Object.fromEntries(LISTS.map(({ key }) => [key, (initial[key] ?? []).join('\n')])) as Record<(typeof LISTS)[number]['key'], string>,
  );

  function submit(e: FormEvent) {
    e.preventDefault();
    onSave({
      headline: headline.trim() || null,
      status: (status || null) as SummaryStatus | null,
      done: lines(lists.done),
      decisions: lines(lists.decisions),
      headsUp: lines(lists.headsUp),
      remaining: lines(lists.remaining),
    });
  }

  return (
    <form onSubmit={submit} aria-label="요약 고치기" className="flex flex-col gap-1.5 rounded-md border bg-muted/40 p-2">
      <Label className="text-xs" htmlFor={headlineId}>
        한 줄 요약 (60자)
      </Label>
      <Input id={headlineId} value={headline} maxLength={60} onChange={(e) => setHeadline(e.target.value)} className="h-7 text-xs" />
      <AppSelect aria-label="요약 상태" size="sm" className="text-xs" value={status} onValueChange={setStatus} options={STATUS_OPTIONS} />
      {LISTS.map(({ key, label, max }) => (
        <label key={key} className="flex flex-col gap-0.5 text-xs">
          <span>
            {label} <span className="text-muted-foreground">(한 줄에 하나, 최대 {max}개)</span>
          </span>
          <textarea
            className={TEXTAREA_CLASS}
            value={lists[key]}
            onChange={(e) => setLists((prev) => ({ ...prev, [key]: e.target.value }))}
          />
        </label>
      ))}
      <div className="flex gap-1">
        <Button type="submit" size="xs" disabled={busy}>
          저장
        </Button>
        <Button type="button" size="xs" variant="ghost" onClick={onCancel}>
          취소
        </Button>
      </div>
    </form>
  );
}

function Snapshot({ title, snap }: { title: string; snap: SummarySnapshot | null }) {
  return (
    <div className="flex flex-col gap-0.5">
      <span className="font-medium text-muted-foreground">{title}</span>
      {snap ? (
        <SessionSummary className="text-xs" structured={snap.structured} summary={snap.summary} expandable={false} />
      ) : (
        <span className="text-muted-foreground">(요약 없음)</span>
      )}
    </div>
  );
}

function EditHistory({ sessionPk, accessKey }: { sessionPk: string; accessKey: string }) {
  const [open, setOpen] = useState(false);
  const [edits, setEdits] = useState<SummaryEdit[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function toggle() {
    const next = !open;
    setOpen(next);
    if (!next) return;
    try {
      setEdits(await api.getSummaryEdits(sessionPk, accessKey));
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '편집 이력을 불러오지 못했습니다.');
    }
  }

  return (
    <>
      <Button type="button" size="xs" variant="ghost" aria-expanded={open} onClick={() => void toggle()}>
        {open ? <ChevronDown aria-hidden="true" /> : <History aria-hidden="true" />}
        편집 이력
      </Button>
      {open && (
        <div role="region" aria-label="요약 편집 이력" className="flex w-full flex-col gap-2 text-xs">
          {error && <ErrorAlert>{error}</ErrorAlert>}
          {edits && edits.length === 0 && <p className="text-muted-foreground">고친 적 없어요. 지금 요약은 AI가 쓴 그대로예요.</p>}
          {edits?.map((e) => (
            <div key={e.id} className="flex flex-col gap-1 rounded-md border p-2">
              <span className="text-muted-foreground">
                <time dateTime={e.editedAt} className="font-mono">
                  {formatShortTime(e.editedAt)}
                </time>{' '}
                · {e.memberName}님이 고침
              </span>
              <Snapshot title="고치기 전" snap={e.before} />
              <Snapshot title="고친 뒤" snap={e.after} />
            </div>
          ))}
        </div>
      )}
    </>
  );
}

interface EditableSessionSummaryProps {
  sessionPk: string;
  structured?: StructuredSummary | null;
  summary: string | null;
  /** 내 세션이고 개인 키로 들어왔을 때만 고친다. */
  canEdit: boolean;
  accessKey: string;
  auto?: Parameters<typeof SessionSummary>[0]['auto'];
  emptyText?: string;
  className?: string;
}

/** 세션 요약 + (내 요약이면) 고치기 + 편집 이력. 고친 요약은 다음 자동 요약이 이어 붙일 때 그대로 이어받는다. */
export function EditableSessionSummary({ sessionPk, structured, summary, canEdit, accessKey, auto, emptyText, className }: EditableSessionSummaryProps) {
  const current = useLiveSummary(sessionPk, structured, summary);
  const [editing, setEditing] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const hasSummary = Boolean(current.structured || current.summary);

  async function save(next: StructuredSummary) {
    setBusy(true);
    try {
      const saved = await api.editSessionSummary(sessionPk, next, accessKey);
      // 같은 화면의 다른 요약 칸도 함께 바뀐다(이 칸도 이 알림으로 바뀜).
      announceSummaryEdit(sessionPk, { structured: saved.structured, summary: saved.summary });
      setEditing(false);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '요약을 저장하지 못했습니다.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex flex-col gap-1">
      {editing ? (
        <SummaryForm initial={startFrom(current.structured, current.summary)} busy={busy} onSave={(n) => void save(n)} onCancel={() => setEditing(false)} />
      ) : (
        <SessionSummary className={className} structured={current.structured} summary={current.summary} auto={auto} emptyText={emptyText} />
      )}
      {error && <ErrorAlert>{error}</ErrorAlert>}
      {hasSummary && !editing && (
        <div className="flex flex-wrap items-center gap-1">
          {canEdit && (
            <Button type="button" size="xs" variant="ghost" onClick={() => setEditing(true)}>
              <Pencil aria-hidden="true" />
              요약 고치기
            </Button>
          )}
          <EditHistory sessionPk={sessionPk} accessKey={accessKey} />
        </div>
      )}
    </div>
  );
}

/** 읽기 전용 세션 요약: 다른 곳에서 요약을 고치면 새로고침 없이 바로 따라 바뀐다. */
export function LiveSessionSummary({
  sessionPk,
  structured,
  summary,
  ...rest
}: { sessionPk: string } & Parameters<typeof SessionSummary>[0]) {
  const current = useLiveSummary(sessionPk, structured, summary);
  return <SessionSummary {...rest} structured={current.structured} summary={current.summary} />;
}
