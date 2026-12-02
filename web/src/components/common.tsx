import type { ReactNode } from 'react';
import { CircleAlert, CircleCheck, Inbox, RefreshCw } from 'lucide-react';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Empty, EmptyDescription, EmptyHeader, EmptyMedia } from '@/components/ui/empty';
import { cn } from '@/lib/utils';

/** 요청 실패 등 오류 문구. 스크린 리더가 바로 읽도록 role="alert"를 쓴다. */
export function ErrorAlert({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <Alert variant="destructive" role="alert" className={cn('border-destructive/40', className)}>
      <CircleAlert aria-hidden="true" />
      <AlertDescription>{children}</AlertDescription>
    </Alert>
  );
}

export function SuccessAlert({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <Alert
      className={cn('border-signal-check-passed/40 bg-signal-check-passed-bg text-signal-check-passed', className)}
    >
      <CircleCheck aria-hidden="true" />
      <AlertDescription className="text-foreground">{children}</AlertDescription>
    </Alert>
  );
}

/** 빈 화면·로딩 안내 */
export function EmptyState({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <Empty className={cn('border border-dashed p-6', className)}>
      <EmptyHeader>
        <EmptyMedia variant="icon">
          <Inbox aria-hidden="true" />
        </EmptyMedia>
        <EmptyDescription>{children}</EmptyDescription>
      </EmptyHeader>
    </Empty>
  );
}

/** 한 번만 보여주는 키 같은 비밀 값 */
export function SecretBox({ label, value, actions }: { label: string; value: string; actions: ReactNode }) {
  return (
    <div className="flex flex-col gap-2 rounded-md border border-signal-overlap/40 bg-signal-overlap-bg p-3">
      <div className="text-xs font-semibold text-signal-overlap">{label}</div>
      <code className="font-mono text-sm break-all text-foreground">{value}</code>
      <div className="flex flex-wrap gap-2">{actions}</div>
    </div>
  );
}

/** 복사 단추가 붙은 한 줄 명령 */
export function CommandLine({ command, copied, onCopy }: { command: string; copied: boolean; onCopy: () => void }) {
  return (
    <div className="mt-1.5 flex items-start gap-2 rounded-md border bg-muted p-2">
      <code className="min-w-0 flex-1 font-mono text-sm break-all">{command}</code>
      <Button type="button" variant="outline" size="xs" onClick={onCopy}>
        {copied ? '복사됨' : '복사'}
      </Button>
    </div>
  );
}

/** 파일 경로·명령 같은 고정폭 글자 */
export function Mono({ children, className }: { children: ReactNode; className?: string }) {
  return <code className={cn('font-mono text-sm break-all', className)}>{children}</code>;
}

/** 자료실 도움말 한 편으로 가는 링크(`?tab=help&doc=<slug>`). 긴 설명 글 대신 빈 화면에서 이 링크를 건다. */
export function HelpLink({ doc, children }: { doc: string; children: ReactNode }) {
  return (
    <a className="text-emphasis underline underline-offset-2" href={`?tab=help&doc=${encodeURIComponent(doc)}`}>
      {children}
    </a>
  );
}

/** 내보낸 팀원 이름 옆 표시(team/01). */
export function LeftBadge() {
  return (
    <span className="ml-1 rounded border border-border px-1 text-xs font-normal text-muted-foreground">나간 팀원</span>
  );
}

/** 팀원 키트가 서버가 아는 최신보다 낮을 때 이름 옆 작은 표시(ops/01). 갱신 방법은 도움말(문제 해결)에 있다. */
export function KitOutdatedBadge({ version }: { version?: string | null }) {
  return (
    <span
      title={`키트 ${version ?? '옛 버전'} — 팀 저장소에서 git pull 뒤 bash .teamai/setup.sh 를 다시 실행하면 사라져요.`}
      className="ml-1 inline-flex items-center gap-0.5 rounded-full border border-signal-overlap-border bg-signal-overlap-bg px-1.5 text-xs font-normal whitespace-nowrap text-signal-overlap"
    >
      <RefreshCw aria-hidden="true" className="size-3" />
      키트 갱신 필요
    </span>
  );
}

/** 아이디가 없는 응답(카드 세션·활동)용: 그 이름이 나간 팀원에만 있고 지금 팀원에는 없으면 true. */
export function isLeftName(members: { name: string; removedAt?: string | null }[], name: string | null | undefined) {
  return (
    !!name &&
    members.some((m) => m.name === name && !!m.removedAt) &&
    !members.some((m) => m.name === name && !m.removedAt)
  );
}

/** 이 아이디가 나간 팀원이면 true. */
export function isLeft(members: { id: string; removedAt?: string | null }[], memberId: string | null | undefined) {
  return !!memberId && members.some((m) => m.id === memberId && !!m.removedAt);
}
