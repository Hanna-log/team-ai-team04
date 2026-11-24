import type { ComponentType, SVGProps } from 'react';
import { Circle, CircleCheck, CircleDot, Eye } from 'lucide-react';
import { cn } from '@/lib/utils';

export type CardStatus = 'todo' | 'in-progress' | 'in-review' | 'done';

/** 작업 카드 상태 4가지의 글자, 아이콘, 색. 색만으로 구분하지 않는다. */
export const CARD_STATUS_STYLES: Record<
  CardStatus,
  { label: string; icon: ComponentType<SVGProps<SVGSVGElement>>; className: string }
> = {
  todo: { label: '할 일', icon: Circle, className: 'text-status-todo bg-status-todo-bg' },
  'in-progress': {
    label: '진행 중',
    icon: CircleDot,
    className: 'text-status-in-progress bg-status-in-progress-bg',
  },
  'in-review': { label: '리뷰 중', icon: Eye, className: 'text-status-in-review bg-status-in-review-bg' },
  done: { label: '완료', icon: CircleCheck, className: 'text-status-done bg-status-done-bg' },
};

interface StatusBadgeProps {
  status: CardStatus;
  className?: string;
}

export function StatusBadge({ status, className }: StatusBadgeProps) {
  const style = CARD_STATUS_STYLES[status];
  const Icon = style.icon;
  return (
    <span
      data-status={status}
      className={cn(
        'inline-flex h-5 shrink-0 items-center gap-1 rounded-sm px-1.5 text-xs font-medium whitespace-nowrap',
        style.className,
        className,
      )}
    >
      <Icon aria-hidden="true" className="size-3" />
      {style.label}
    </span>
  );
}
