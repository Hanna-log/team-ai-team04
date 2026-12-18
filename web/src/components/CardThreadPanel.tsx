import { useCallback, useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import {
  ArrowRightLeft,
  Bot,
  Check,
  ChevronDown,
  GitPullRequestArrow,
  ChevronRight,
  GitCommitHorizontal,
  MessageSquare,
  ShieldAlert,
  ShieldCheck,
  TriangleAlert,
  UserRound,
} from 'lucide-react';
import { api, ApiError } from '../api';
import { formatActivityTime, formatShortTime } from '../format';
import type { CardComment, CardReview, CardStatusApi, CardThreadItem, MemberInfo } from '../types';
import { CARD_STATUS_STYLES } from './StatusBadge';
import { ErrorAlert, isLeft, LeftBadge, Mono } from './common';
import { LiveSessionSummary } from './SummaryEditor';
import { Button } from '@/components/ui/button';

export const MAX_COMMENT_LENGTH = 2000;

const STATUS_LABEL: Record<CardStatusApi, string> = {
  TODO: CARD_STATUS_STYLES.todo.label,
  IN_PROGRESS: CARD_STATUS_STYLES['in-progress'].label,
  IN_REVIEW: CARD_STATUS_STYLES['in-review'].label,
  DONE: CARD_STATUS_STYLES.done.label,
};

const TEXTAREA_CLASS =
  'min-h-16 w-full rounded-lg border border-input bg-transparent px-2.5 py-1.5 text-sm outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 dark:bg-input/30';

/** 팀 전체 부르기(`@전체`, `@everyone`). 서버와 같게 바로 뒤에 글자가 붙으면(@전체회의) 아니다. */
export const EVERYONE_NAME = '전체';
const EVERYONE_RE = /^(전체|everyone)(?![\p{L}\p{N}_])/iu;

/** 댓글 본문: 줄바꿈은 그대로, `#3`은 그 카드 링크, `@이름`·`@전체`는 강조. 글자만 다룬다(HTML 해석 없음). */
export function CommentBody({ body, memberNames }: { body: string; memberNames: string[] }) {
  const names = [...memberNames].filter(Boolean).sort((a, b) => b.length - a.length);
  const parts: ReactNode[] = [];
  const re = /#(\d+)|@(\S+)/g;
  let last = 0;
  let m: RegExpExecArray | null;
  let key = 0;
  while ((m = re.exec(body)) !== null) {
    if (m[1]) {
      parts.push(body.slice(last, m.index));
      parts.push(
        <a key={key++} href={`?tab=board&card=${m[1]}`} className="font-mono text-primary underline-offset-2 hover:underline">
          #{m[1]}
        </a>,
      );
      last = m.index + m[0].length;
      continue;
    }
    const rest = body.slice(m.index + 1);
    const name = names.find((n) => rest.startsWith(n)) ?? EVERYONE_RE.exec(rest)?.[0];
    if (!name) continue;
    parts.push(body.slice(last, m.index));
    parts.push(
      <span key={key++} className="font-medium text-primary">
        @{name}
      </span>,
    );
    last = m.index + 1 + name.length;
    re.lastIndex = last;
  }
  parts.push(body.slice(last));
  return <p className="text-sm whitespace-pre-wrap break-words">{parts}</p>;
}

/** `@`를 친 뒤 고를 팀원 후보. 커서 바로 앞이 `@글자…`일 때만. */
export function mentionQuery(text: string, cursor: number): string | null {
  const m = /(^|\s)@([^\s@]*)$/.exec(text.slice(0, cursor));
  return m ? m[2] : null;
}

interface CommentEditorProps {
  initial?: string;
  members: MemberInfo[];
  label: string;
  submitLabel: string;
  busy: boolean;
  onSubmit: (body: string) => Promise<boolean>;
  onCancel?: () => void;
}

function CommentEditor({ initial = '', members, label, submitLabel, busy, onSubmit, onCancel }: CommentEditorProps) {
  const [text, setText] = useState(initial);
  const [query, setQuery] = useState<string | null>(null);
  const ref = useRef<HTMLTextAreaElement>(null);
  // 팀원 이름 + 맨 끝에 `@전체`(팀 채널로 한 번에 알림). 이름은 1:1 메시지로 간다.
  const candidates =
    query === null
      ? []
      : [
          ...members.filter((m) => m.name.startsWith(query)).slice(0, 6),
          ...(EVERYONE_NAME.startsWith(query) ? [{ id: '__everyone', name: EVERYONE_NAME }] : []),
        ];

  function update(value: string, cursor: number) {
    setText(value);
    setQuery(mentionQuery(value, cursor));
  }

  function pick(name: string) {
    const el = ref.current;
    const cursor = el?.selectionStart ?? text.length;
    const before = text.slice(0, cursor).replace(/@([^\s@]*)$/, `@${name} `);
    const next = before + text.slice(cursor);
    setText(next);
    setQuery(null);
    requestAnimationFrame(() => {
      el?.focus();
      el?.setSelectionRange(before.length, before.length);
    });
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!text.trim()) return;
    if (await onSubmit(text)) {
      setText('');
      setQuery(null);
    }
  }

  return (
    <form onSubmit={submit} className="relative flex flex-col gap-1">
      <textarea
        ref={ref}
        aria-label={label}
        value={text}
        maxLength={MAX_COMMENT_LENGTH}
        placeholder="작업 얘기를 남겨요. @이름은 그 사람에게만, @전체는 팀 채널로 알리고 #번호로 카드를 이어요."
        className={TEXTAREA_CLASS}
        onChange={(e) => update(e.target.value, e.target.selectionStart)}
        onKeyDown={(e) => {
          if (candidates.length > 0 && (e.key === 'Enter' || e.key === 'Tab')) {
            e.preventDefault();
            pick(candidates[0].name);
          } else if (e.key === 'Escape') {
            setQuery(null);
          }
        }}
      />
      {candidates.length > 0 && (
        <ul role="listbox" aria-label="부를 팀원" className="flex flex-wrap gap-1 rounded-md border bg-popover p-1 text-popover-foreground">
          {candidates.map((m) => (
            <li key={m.id}>
              <button
                type="button"
                role="option"
                aria-selected={false}
                className="rounded-sm px-2 py-0.5 text-sm hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none"
                onMouseDown={(e) => e.preventDefault()}
                onClick={() => pick(m.name)}
              >
                @{m.name}
                {m.id === '__everyone' && <span className="ml-1 text-xs text-muted-foreground">팀 채널</span>}
              </button>
            </li>
          ))}
        </ul>
      )}
      <div className="flex items-center justify-between gap-1">
        <span className="font-mono text-xs text-muted-foreground">
          {text.length}/{MAX_COMMENT_LENGTH}
        </span>
        <span className="flex gap-1">
          {onCancel && (
            <Button type="button" size="xs" variant="ghost" onClick={onCancel}>
              취소
            </Button>
          )}
          <Button type="submit" size="xs" disabled={busy || !text.trim()}>
            {submitLabel}
          </Button>
        </span>
      </div>
    </form>
  );
}

function itemIcon(kind: CardThreadItem['kind'], failed: boolean) {
  switch (kind) {
    case 'SESSION':
      return <Bot aria-hidden="true" className="size-3.5" />;
    case 'COMMIT':
      return <GitCommitHorizontal aria-hidden="true" className="size-3.5" />;
    case 'OVERLAP':
    case 'OVERLAP_CONTINUED':
      return <TriangleAlert aria-hidden="true" className="size-3.5 text-signal-overlap" />;
    case 'ARCH_CHECK':
      return failed ? (
        <ShieldAlert aria-hidden="true" className="size-3.5 text-signal-check-failed" />
      ) : (
        <ShieldCheck aria-hidden="true" className="size-3.5 text-signal-check-passed" />
      );
    case 'ASSIGNEE_CHANGED':
      return <UserRound aria-hidden="true" className="size-3.5" />;
    case 'STATUS_CHANGED':
      return <ArrowRightLeft aria-hidden="true" className="size-3.5" />;
    default:
      return <MessageSquare aria-hidden="true" className="size-3.5" />;
  }
}

function autoText(item: CardThreadItem): ReactNode {
  const who = item.memberName ?? '팀 키';
  switch (item.kind) {
    case 'SESSION':
      return `${who}의 AI 세션${item.session?.active ? ' · 진행 중' : ''}`;
    case 'COMMIT':
      return (
        <>
          {who} · 직접 작업 커밋 <Mono className="text-xs">{item.session?.commit?.hash}</Mono>{' '}
          {item.session?.commit?.message ?? '(메시지 없음)'}
        </>
      );
    case 'OVERLAP': {
      const o = item.overlap!;
      const other = o.humanWork ? `${o.withMemberName}(직접 작업)` : o.withCardTitle ? `${o.withMemberName}의 ${o.withCardTitle}` : `${o.withMemberName}의 세션`;
      return `겹침 · ${other} — ${o.files.join(', ')}`;
    }
    case 'ARCH_CHECK': {
      const c = item.archCheck!;
      const name = c.kind === 'n-plus-one' ? 'N+1 검사' : '아키텍처 검사';
      const result = c.result === 'passed' ? '통과' : c.result === 'timeout' ? '시간 초과' : '실패';
      return `${who}의 세션 끝 ${name} ${result}`;
    }
    case 'ASSIGNEE_CHANGED': {
      const a = item.activity!;
      return `${who} · 담당자 변경 ${a.fromMemberName ?? '(없음)'} → ${a.toMemberName ?? '(없음)'}`;
    }
    case 'STATUS_CHANGED': {
      const s = item.statusMove!;
      return `${item.memberName ?? '팀 키·자동'} · ${STATUS_LABEL[s.from]} → ${STATUS_LABEL[s.to]}`;
    }
    case 'OVERLAP_CONTINUED': {
      const a = item.activity!;
      return `${who} · 겹침 경고 뒤 계속 고침 ${a.filePath ?? ''}`;
    }
    default:
      return null;
  }
}

function AutoItem({ item }: { item: CardThreadItem }) {
  const session = item.kind === 'SESSION' ? item.session : null;
  return (
    <li className="flex gap-2 text-xs text-muted-foreground" aria-label={`자동 기록 ${item.kind}`}>
      <span className="mt-0.5">{itemIcon(item.kind, item.archCheck?.result === 'failed')}</span>
      <div className="flex min-w-0 flex-1 flex-col gap-0.5">
        <span>
          <time dateTime={item.at} className="font-mono">
            {formatActivityTime(item.at)}
          </time>{' '}
          · {autoText(item)}
        </span>
        {session && (
          <LiveSessionSummary
            sessionPk={session.id}
            className="text-xs text-foreground"
            structured={session.structured}
            summary={session.summary}
            emptyText="(요약 없음)"
          />
        )}
      </div>
    </li>
  );
}

const REVIEW_LABEL: Record<CardReview['state'], string> = {
  APPROVED: '승인',
  CHANGES_REQUESTED: '수정 요청',
  COMMENTED: '의견',
};

export const REVIEW_EXCERPT = 200;

/** PR 리뷰: 누가(봇 표시), 승인/수정 요청/의견, 본문 앞부분, 줄 단위 의견(펼치기), PR 링크. 수정 요청은 눈에 띄게. */
function ReviewItem({ review }: { review: CardReview }) {
  const [open, setOpen] = useState(false);
  const changes = review.state === 'CHANGES_REQUESTED';
  const body = review.body ?? '';
  const excerpt = body.length > REVIEW_EXCERPT ? `${body.slice(0, REVIEW_EXCERPT - 1)}…` : body;
  return (
    <li
      aria-label={`${review.author}의 리뷰 ${REVIEW_LABEL[review.state]}`}
      className={`flex flex-col gap-1 rounded-md border p-2 ${changes ? 'border-signal-check-failed bg-signal-check-failed/5' : 'bg-background'}`}
    >
      <span className="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
        {changes ? (
          <GitPullRequestArrow aria-hidden="true" className="size-3.5 text-signal-check-failed" />
        ) : review.state === 'APPROVED' ? (
          <Check aria-hidden="true" className="size-3.5 text-signal-check-passed" />
        ) : (
          <GitPullRequestArrow aria-hidden="true" className="size-3.5" />
        )}
        <span className="font-medium text-foreground">{review.author}</span>
        {review.bot && <span className="rounded-sm border px-1 text-[0.65rem]">봇</span>}
        <span className={changes ? 'font-semibold text-signal-check-failed' : ''}>{REVIEW_LABEL[review.state]}</span>
        ·
        <time dateTime={review.submittedAt} className="font-mono">
          {formatShortTime(review.submittedAt)}
        </time>
        ·
        {review.prUrl ? (
          <a href={review.prUrl} target="_blank" rel="noopener noreferrer" className="font-mono text-primary underline-offset-2 hover:underline">
            PR #{review.prNumber}
          </a>
        ) : (
          <span className="font-mono">PR #{review.prNumber}</span>
        )}
      </span>
      {excerpt && <p className="text-sm whitespace-pre-wrap break-words">{excerpt}</p>}
      {review.comments.length > 0 && (
        <>
          <Button type="button" size="xs" variant="ghost" className="self-start" aria-expanded={open} onClick={() => setOpen((v) => !v)}>
            {open ? <ChevronDown aria-hidden="true" /> : <ChevronRight aria-hidden="true" />}
            줄 단위 의견 {review.comments.length}개
          </Button>
          {open && (
            <ul className="flex flex-col gap-1 pl-2" aria-label="줄 단위 의견">
              {review.comments.map((c, i) => (
                <li key={i} className="text-xs">
                  <Mono className="text-xs">
                    {c.path ?? '(파일 없음)'}
                    {c.line ? `:${c.line}` : ''}
                  </Mono>{' '}
                  <span className="whitespace-pre-wrap break-words">{c.body}</span>
                </li>
              ))}
            </ul>
          )}
        </>
      )}
    </li>
  );
}

interface CommentItemProps {
  comment: CardComment;
  /** 나간 팀원까지(이름 강조·'나간 팀원' 표시용) */
  members: MemberInfo[];
  /** @부르기 후보(지금 팀원만) */
  candidates: MemberInfo[];
  canWrite: boolean;
  busy: boolean;
  onEdit: (body: string) => Promise<boolean>;
  onDelete: () => void;
}

function CommentItem({ comment, members, candidates, canWrite, busy, onEdit, onDelete }: CommentItemProps) {
  const [editing, setEditing] = useState(false);
  // 지운 댓글은 되돌릴 수 없어 한 번 더 묻는다.
  const [confirmDelete, setConfirmDelete] = useState(false);
  return (
    <li aria-label={`${comment.memberName}의 댓글`} className="flex flex-col gap-1 rounded-md border bg-background p-2">
      <span className="flex flex-wrap items-center justify-between gap-1.5 text-sm text-muted-foreground">
        <span>
          <MessageSquare aria-hidden="true" className="mr-1 inline size-3.5" />
          <span className="font-medium text-foreground">{comment.memberName}</span>
          {isLeft(members, comment.memberId) && <LeftBadge />} ·{' '}
          <time dateTime={comment.createdAt} className="font-mono">
            {formatShortTime(comment.createdAt)}
          </time>
          {comment.editedAt ? ' · 고침' : ''}
        </span>
        {comment.mine && canWrite && !editing && !confirmDelete && (
          <span className="flex gap-1">
            <Button type="button" size="xs" variant="ghost" onClick={() => setEditing(true)}>
              고치기
            </Button>
            <Button type="button" size="xs" variant="ghost" disabled={busy} onClick={() => setConfirmDelete(true)}>
              지우기
            </Button>
          </span>
        )}
        {confirmDelete && (
          <span className="flex items-center gap-1" role="group" aria-label="댓글 지우기 확인">
            <span>지우면 되돌릴 수 없어요.</span>
            <Button
              type="button"
              size="xs"
              variant="destructive"
              disabled={busy}
              onClick={() => {
                setConfirmDelete(false);
                onDelete();
              }}
            >
              지우기 확인
            </Button>
            <Button type="button" size="xs" variant="ghost" onClick={() => setConfirmDelete(false)}>
              취소
            </Button>
          </span>
        )}
      </span>
      {editing ? (
        <CommentEditor
          initial={comment.body}
          members={candidates}
          label="댓글 고치기"
          submitLabel="저장"
          busy={busy}
          onCancel={() => setEditing(false)}
          onSubmit={async (body) => {
            const ok = await onEdit(body);
            if (ok) setEditing(false);
            return ok;
          }}
        />
      ) : (
        <CommentBody body={comment.body} memberNames={members.map((m) => m.name)} />
      )}
    </li>
  );
}

interface CardThreadPanelProps {
  cardId: string;
  accessKey: string;
  /** 개인 키로 들어왔으면 true. 팀 키는 읽기만 한다. */
  canWrite: boolean;
  /** 나간 팀원까지(지난 댓글의 이름 강조·'나간 팀원' 표시용) */
  members: MemberInfo[];
  /** @부르기 자동완성 후보: 지금 팀원만(서버가 거른 목록). 없으면 `members`에서 나간 팀원을 뺀다. */
  mentionCandidates?: MemberInfo[];
  defaultOpen?: boolean;
}

/** 카드 대화: 세션 요약·직접 작업·겹침·검사·담당자 변경·상태 이동과 팀원 댓글을 시간순으로. */
export function CardThreadPanel({
  cardId,
  accessKey,
  canWrite,
  members,
  mentionCandidates,
  defaultOpen = false,
}: CardThreadPanelProps) {
  const candidates = mentionCandidates ?? members.filter((m) => !m.removedAt);
  const [open, setOpen] = useState(defaultOpen);
  const [items, setItems] = useState<CardThreadItem[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const panelId = `thread-${cardId}`;

  const load = useCallback(async () => {
    try {
      const thread = await api.getCardThread(cardId, accessKey);
      setItems(thread.items);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '카드 대화를 불러오지 못했습니다.');
    }
  }, [cardId, accessKey]);

  useEffect(() => {
    if (open) void load();
  }, [open, load]);

  async function run(action: () => Promise<unknown>): Promise<boolean> {
    setBusy(true);
    try {
      await action();
      await load();
      return true;
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '저장하지 못했습니다.');
      return false;
    } finally {
      setBusy(false);
    }
  }

  const commentCount = items?.filter((i) => i.kind === 'COMMENT').length;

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
        대화{commentCount !== undefined ? ` · 댓글 ${commentCount}개` : ''}
      </Button>
      {open && (
        <div id={panelId} role="region" aria-label="카드 대화" className="flex flex-col gap-2">
          {error && <ErrorAlert>{error}</ErrorAlert>}
          {items && items.length === 0 && <p className="text-muted-foreground">아직 기록이 없어요.</p>}
          {items && items.length > 0 && (
            <ol className="flex flex-col gap-2">
              {items.map((item, i) =>
                item.kind === 'COMMENT' && item.comment ? (
                  <CommentItem
                    key={item.comment.id}
                    comment={item.comment}
                    members={members}
                    candidates={candidates}
                    canWrite={canWrite}
                    busy={busy}
                    onEdit={(body) => run(() => api.editComment(item.comment!.id, body, accessKey))}
                    onDelete={() => void run(() => api.deleteComment(item.comment!.id, accessKey))}
                  />
                ) : item.kind === 'REVIEW' && item.review ? (
                  <ReviewItem key={`review-${item.at}-${i}`} review={item.review} />
                ) : (
                  <AutoItem key={`${item.kind}-${item.at}-${i}`} item={item} />
                ),
              )}
            </ol>
          )}
          {canWrite ? (
            <CommentEditor
              members={candidates}
              label="댓글 쓰기"
              submitLabel="남기기"
              busy={busy}
              onSubmit={(body) => run(() => api.writeComment(cardId, body, accessKey))}
            />
          ) : (
            <p className="text-muted-foreground">댓글은 팀원이 자기 개인 키로 들어와서 써요. 팀 키는 읽기만 해요.</p>
          )}
        </div>
      )}
    </section>
  );
}
