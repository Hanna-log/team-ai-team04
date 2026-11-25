import { SignalNotice } from './SignalNotice';
import { formatShortTime } from '@/format';
import type { PendingRuleChange } from '@/types';

interface RuleChangeBannerProps {
  pending: PendingRuleChange[];
  /** '변경 보기'를 누르면 공용 규칙 화면의 그 파일로 간다 */
  onOpen: (path: string) => void;
}

/**
 * 승인 대기이거나 숨은 지시 의심이 있는 공용 규칙 변경이 있으면 계획판·팀 기록 위쪽에 보이는 경고 띠.
 * 숨은 지시 의심이 하나라도 있으면 그것을 먼저 보여 준다. 없으면 아무것도 그리지 않는다.
 */
export function RuleChangeBanner({ pending, onOpen }: RuleChangeBannerProps) {
  if (pending.length === 0) return null;
  const suspicious = pending.find((p) => p.suspicious || (p.findings?.length ?? 0) > 0);
  const latest = suspicious ?? pending[0];
  const first = latest.findings?.[0];
  return (
    <SignalNotice
      kind="unapproved-rule-change"
      label={suspicious ? '숨은 지시 의심: 공용 규칙을 확인하세요' : '공용 규칙이 승인 없이 바뀌었어요'}
    >
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <code className="font-mono text-xs">{latest.path}</code>
        {first && (
          <span className="text-xs">
            {first.line}번째 줄 <code className="font-mono break-all">{first.excerpt}</code>
          </span>
        )}
        <span className="text-muted-foreground">
          {latest.memberName ?? '알 수 없는 팀원'} · {formatShortTime(latest.occurredAt)}
          {pending.length > 1 && ` · 외 ${pending.length - 1}건`}
        </span>
        <button
          type="button"
          onClick={() => onOpen(latest.path)}
          className="ml-auto font-medium underline underline-offset-2 focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none"
        >
          변경 보기
        </button>
      </div>
    </SignalNotice>
  );
}
