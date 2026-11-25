import type { ArchCheckResult } from '@/types';
import { SignalNotice } from './SignalNotice';

function seconds(ms: number): string {
  return ms >= 1000 ? `${Math.round(ms / 1000)}초` : `${ms}ms`;
}

/** 계획판 카드의 마지막 아키텍처 검사 결과 배지. 실패면 어긴 규칙·파일 요약을 함께 보여준다. */
export function ArchCheckBadge({ check }: { check: ArchCheckResult }) {
  const took = seconds(check.durationMs);
  if (check.result === 'passed') {
    return <SignalNotice kind="check-passed" label={`아키텍처 검사 통과 · ${took}`} />;
  }
  if (check.result === 'timeout') {
    return <SignalNotice kind="blocked" label={`아키텍처 검사 시간 초과 · ${took}`} />;
  }
  if (check.kind === 'n-plus-one') {
    return (
      <SignalNotice kind="n-plus-one" label={`N+1 의심 · 쿼리 수 검사 실패 · ${took}`}>
        <p className="mt-1 text-xs break-words">{check.summary ?? '쿼리 수가 상한을 넘었어요.'}</p>
      </SignalNotice>
    );
  }
  return (
    <SignalNotice kind="check-failed" label={`아키텍처 검사 실패 · ${took}`}>
      <p className="mt-1 text-xs break-words">{check.summary ?? '어긴 규칙을 읽지 못했어요.'}</p>
    </SignalNotice>
  );
}
