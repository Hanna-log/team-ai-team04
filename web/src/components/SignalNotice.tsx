import type { ComponentType, ReactNode, SVGProps } from 'react';
import { Ban, CircleCheck, CircleX, Database, Layers, ShieldAlert } from 'lucide-react';
import { cn } from '@/lib/utils';

export type SignalKind =
  | 'overlap'
  | 'blocked'
  | 'check-failed'
  | 'n-plus-one'
  | 'check-passed'
  | 'unapproved-rule-change';

interface SignalStyle {
  label: string;
  icon: ComponentType<SVGProps<SVGSVGElement>>;
  className: string;
  /** 문제를 알리는 종류인지(검사 통과만 false) */
  warning: boolean;
}

/** 경고·결과 종류마다 글자, 아이콘, 색을 함께 정한다. 색만으로 구분하지 않는다. */
export const SIGNAL_STYLES: Record<SignalKind, SignalStyle> = {
  overlap: {
    label: '겹침',
    icon: Layers,
    className: 'text-signal-overlap bg-signal-overlap-bg border-signal-overlap-border',
    warning: true,
  },
  blocked: {
    label: '막힘',
    icon: Ban,
    className: 'text-signal-blocked bg-signal-blocked-bg border-signal-blocked/40',
    warning: true,
  },
  'check-failed': {
    label: '검사 실패',
    icon: CircleX,
    className: 'text-signal-check-failed bg-signal-check-failed-bg border-signal-check-failed-border',
    warning: true,
  },
  'n-plus-one': {
    label: 'N+1 의심',
    icon: Database,
    className: 'text-signal-n-plus-one bg-signal-n-plus-one-bg border-signal-n-plus-one/40',
    warning: true,
  },
  'check-passed': {
    label: '검사 통과',
    icon: CircleCheck,
    className: 'text-signal-check-passed bg-signal-check-passed-bg border-signal-check-passed-border',
    warning: false,
  },
  'unapproved-rule-change': {
    label: '승인 안 된 규칙 변경',
    icon: ShieldAlert,
    className: 'text-signal-unapproved-rule bg-signal-unapproved-rule-bg border-signal-unapproved-rule-border',
    warning: true,
  },
};

interface SignalNoticeProps {
  kind: SignalKind;
  /** 종류 글자 대신 보여줄 짧은 글자(예: '검사 통과 3') */
  label?: string;
  /** 있으면 경고 상자(block)로, 없으면 한 줄 배지(inline)로 보여준다 */
  children?: ReactNode;
  className?: string;
}

/** 겹침·막힘 같은 경고와 검사 결과를 아이콘 + 글자 + 색으로 보여준다. */
export function SignalNotice({ kind, label, children, className }: SignalNoticeProps) {
  const style = SIGNAL_STYLES[kind];
  const Icon = style.icon;
  const text = label ?? style.label;

  if (children === undefined) {
    return (
      <span
        data-signal={kind}
        className={cn(
          'inline-flex h-5 shrink-0 items-center gap-1 rounded-sm border px-1.5 text-xs font-medium whitespace-nowrap',
          style.className,
          className,
        )}
      >
        <Icon aria-hidden="true" className="size-3" />
        {text}
      </span>
    );
  }

  return (
    <div
      role={style.warning ? 'alert' : 'status'}
      data-signal={kind}
      className={cn('flex items-start gap-2 rounded-md border px-3 py-2 text-sm', style.className, className)}
    >
      <Icon aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
      <div className="min-w-0">
        <strong className="font-semibold">{text}</strong>
        <div className="text-foreground">{children}</div>
      </div>
    </div>
  );
}
