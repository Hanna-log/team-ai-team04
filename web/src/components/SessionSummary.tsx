import { useId, useState } from 'react';
import type { ComponentType, ReactNode, SVGProps } from 'react';
import { Ban, ChevronDown, ChevronRight, CircleCheck, CircleDot } from 'lucide-react';
import { agentLabel } from '../format';
import type { StructuredSummary, SummaryStatus } from '../types';
import { Button } from '@/components/ui/button';
import { cn } from '@/lib/utils';

/** 정해진 칸 요약의 상태 3가지. 색만으로 구분하지 않도록 아이콘·글자를 함께 쓴다. */
const SUMMARY_STATUS_STYLES: Record<
  SummaryStatus,
  { label: string; icon: ComponentType<SVGProps<SVGSVGElement>>; className: string }
> = {
  done: { label: '완료', icon: CircleCheck, className: 'text-status-done bg-status-done-bg' },
  in_progress: { label: '진행 중', icon: CircleDot, className: 'text-status-in-progress bg-status-in-progress-bg' },
  blocked: { label: '막힘', icon: Ban, className: 'text-signal-blocked bg-signal-blocked-bg' },
};

export function SummaryStatusBadge({ status }: { status: SummaryStatus }) {
  const style = SUMMARY_STATUS_STYLES[status];
  if (!style) return null;
  const Icon = style.icon;
  return (
    <span
      data-summary-status={status}
      className={cn(
        'inline-flex h-5 shrink-0 items-center gap-1 rounded-sm px-1.5 text-xs font-medium whitespace-nowrap',
        style.className,
      )}
    >
      <Icon aria-hidden="true" className="size-3" />
      {style.label}
    </span>
  );
}

/** 기록에서 계산한 자동 칸. */
export interface SummaryAutoFields {
  cardTitle?: string | null;
  fileCount: number;
  testsPassed: number;
  testsFailed: number;
  durationSeconds?: number | null;
  /** 본인 세션일 때만 넘긴다(다른 팀원이 쓰는 AI 도구는 보여 주지 않는다). */
  agent?: string | null;
}

export function formatDuration(seconds: number | null | undefined): string | null {
  if (seconds == null || seconds < 0) return null;
  if (seconds < 60) return `${seconds}초`;
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes}분`;
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return m ? `${h}시간 ${m}분` : `${h}시간`;
}

export function AutoFieldsLine({ auto }: { auto: SummaryAutoFields }) {
  const duration = formatDuration(auto.durationSeconds);
  const parts: ReactNode[] = [];
  if (auto.cardTitle) parts.push(<span key="card">카드 {auto.cardTitle}</span>);
  parts.push(<span key="files">파일 {auto.fileCount}개</span>);
  if (auto.testsPassed > 0 || auto.testsFailed > 0) {
    parts.push(
      <span key="tests" aria-label={`테스트 통과 ${auto.testsPassed}회, 실패 ${auto.testsFailed}회`}>
        테스트 <span className="text-signal-check-passed">✓{auto.testsPassed}</span>{' '}
        <span className="text-signal-check-failed">✗{auto.testsFailed}</span>
      </span>,
    );
  }
  if (duration) parts.push(<span key="time">{duration}</span>);
  if (auto.agent) parts.push(<span key="agent">{agentLabel(auto.agent)}</span>);
  return (
    <p data-testid="summary-auto" className="flex flex-wrap items-center gap-x-1 text-xs text-muted-foreground">
      {parts.map((p, i) => (
        <span key={i} className="inline-flex items-center gap-1">
          {i > 0 && <span aria-hidden="true">·</span>}
          {p}
        </span>
      ))}
    </p>
  );
}

function Items({ title, items }: { title: string; items: string[] }) {
  if (items.length === 0) return null;
  return (
    <div className="flex flex-col gap-0.5">
      <h4 className="text-xs font-medium text-muted-foreground">{title}</h4>
      <ul className="flex list-disc flex-col gap-0.5 pl-4">
        {items.map((item, i) => (
          <li key={i}>{item}</li>
        ))}
      </ul>
    </div>
  );
}

interface SessionSummaryProps {
  structured?: StructuredSummary | null;
  summary: string | null;
  /** 없으면 자동 칸 줄을 그리지 않는다(인수인계처럼 파일을 따로 보여 줄 때). */
  auto?: SummaryAutoFields;
  /** false면 펼치기 단추를 두지 않는다(단추 안에 놓일 때). */
  expandable?: boolean;
  emptyText?: string;
  /** 인수인계: 남은 일과 결정과 이유를 맨 앞 기본 보기에 둔다. */
  handoff?: boolean;
  className?: string;
}

/**
 * 세션 요약 한 덩어리. 기본: 한 줄 요약·상태 배지·한 일·자동 칸 한 줄.
 * 펼치면: 결정과 이유·팀원이 알아야 할 것·남은 일. 정해진 칸이 없으면 옛 자유 문장 요약을 보여 준다.
 */
export function SessionSummary({
  structured,
  summary,
  auto,
  expandable = true,
  emptyText = '세션 요약 대기 중',
  handoff = false,
  className,
}: SessionSummaryProps) {
  const [open, setOpen] = useState(false);
  const panelId = useId();
  const done = structured?.done ?? [];
  const decisions = structured?.decisions ?? [];
  const headsUp = structured?.headsUp ?? [];
  const remaining = structured?.remaining ?? [];
  const hasMore = (handoff ? 0 : decisions.length + remaining.length) + headsUp.length > 0;

  return (
    <div className={cn('flex flex-col gap-1.5 text-sm', className)}>
      {structured ? (
        <>
          {handoff && (
            <>
              <Items title="남은 일·막힌 점" items={remaining} />
              <Items title="결정과 이유" items={decisions} />
            </>
          )}
          <div className="flex flex-wrap items-center gap-1.5">
            {structured.status && <SummaryStatusBadge status={structured.status} />}
            {structured.headline && <p className="font-medium">{structured.headline}</p>}
          </div>
          <Items title="한 일" items={done} />
        </>
      ) : (
        <p className={cn('whitespace-pre-wrap', !summary && 'text-muted-foreground')}>{summary || emptyText}</p>
      )}
      {auto && <AutoFieldsLine auto={auto} />}
      {structured && hasMore && expandable && (
        <>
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
            {open ? '접기' : '결정·알릴 것·남은 일 보기'}
          </Button>
          {open && (
            <div id={panelId} role="region" aria-label="요약 자세히" className="flex flex-col gap-1.5">
              {!handoff && <Items title="결정과 이유" items={decisions} />}
              <Items title="팀원이 알아야 할 것" items={headsUp} />
              {!handoff && <Items title="남은 일·막힌 점" items={remaining} />}
            </div>
          )}
        </>
      )}
    </div>
  );
}
