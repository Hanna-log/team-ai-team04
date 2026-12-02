import type { ReactNode } from 'react';
import { Bot, Eye, GitCommitHorizontal, Handshake, KanbanSquare, MessageSquare, MessageSquareQuote } from 'lucide-react';
import { kindLabel, splitHighlights, type SearchHit, type SearchKind } from '../search';
import { Avatar } from './Avatar';
import { LeftBadge } from './common';
import { cn } from '@/lib/utils';

/*
 * 검색 결과 한 줄의 조각들. 검색 화면(SearchTab)과 ⌘K 창 미리 보기(CommandPalette)가 함께 쓴다.
 * ⌘K 창은 첫 묶음에 들어가므로 이 파일을 따로 두어 검색 화면은 열 때 받도록 나눈다(ui/02 코드 나누기).
 */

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

/** ⌘K 창 미리 보기 한 줄(종류 태그·제목·강조 조각). */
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
