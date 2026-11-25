import { useEffect, useState } from 'react';
import { api, ApiError } from '@/api';
import { cn } from '@/lib/utils';
import { formatDateTime } from '@/format';
import type { MeResponse, RuleVersion, RulesOverview } from '@/types';
import { EmptyState, ErrorAlert } from './common';
import { SignalNotice } from './SignalNotice';
import { RuleFindings, revealInvisible } from './RuleFindings';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';

interface RulesTabProps {
  me: MeResponse;
  accessKey: string;
  /** 경고 띠의 '변경 보기'로 들어오면 이 파일을 먼저 연다 */
  initialPath?: string | null;
  /** 승인 대기 목록이 바뀌면 알린다(경고 띠 갱신) */
  onPendingChange?: (pending: RulesOverview['pending']) => void;
}

const STATUS_LABEL = { BASELINE: '기준', APPROVED: '승인됨 · 기준', SUPERSEDED: '대체됨' } as const;

const DIFF_MARK = { add: '+', del: '−', same: ' ' } as const;

/** 공용 규칙: 파일별 버전 이력과 앞 버전과의 차이. 팀에서 처음 받은 버전이 기준, 그 뒤 변경은 승인 대기. */
export function RulesTab({ me, accessKey, initialPath, onPendingChange }: RulesTabProps) {
  const [overview, setOverview] = useState<RulesOverview | null>(null);
  const [path, setPath] = useState<string | null>(initialPath ?? null);
  const [history, setHistory] = useState<RuleVersion[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [approving, setApproving] = useState<string | null>(null);
  const [reload, setReload] = useState(0);

  useEffect(() => {
    api
      .getRules(me.team.id, accessKey)
      .then((o) => {
        setOverview(o);
        setPath((p) => p ?? o.files[0]?.path ?? null);
        onPendingChange?.(o.pending);
      })
      .catch((err) => setError(err instanceof ApiError ? err.message : '공용 규칙을 불러오지 못했습니다.'));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [me.team.id, accessKey, reload]);

  useEffect(() => {
    if (!path) return;
    api
      .getRuleHistory(me.team.id, path, accessKey)
      .then(setHistory)
      .catch((err) => setError(err instanceof ApiError ? err.message : '이력을 불러오지 못했습니다.'));
  }, [me.team.id, path, accessKey, reload]);

  async function approve(versionId: string) {
    setApproving(versionId);
    setError(null);
    try {
      await api.approveRule(me.team.id, versionId, accessKey);
      setReload((n) => n + 1);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '승인하지 못했습니다.');
    } finally {
      setApproving(null);
    }
  }

  /** 승인할 수 없는 이유. null이면 승인할 수 있다. */
  function blockedReason(v: RuleVersion): string | null {
    if (me.kind !== 'MEMBER' || !me.member) return '승인은 팀원 기록 키로 접속해야 할 수 있어요.';
    if (v.memberId && v.memberId === me.member.id) return '내가 바꾼 변경은 다른 팀원이 승인해야 해요.';
    return null;
  }

  return (
    <section aria-labelledby="rules-title" className="flex flex-col gap-4">
      <header className="flex flex-col gap-1">
        <h1 id="rules-title" className="text-xl font-semibold">
          공용 규칙
        </h1>
        <p className="text-sm text-muted-foreground">
          팀원 AI가 읽는 규칙 파일의 바뀐 이력이에요. 팀에서 처음 받은 버전이 기준이고, 그 뒤 변경은 바꾼 사람이
          아닌 다른 팀원이 승인하면 새 기준이 돼요.
        </p>
      </header>
      {error && <ErrorAlert>{error}</ErrorAlert>}
      {overview && overview.files.length === 0 && (
        <EmptyState>아직 받은 공용 규칙 파일이 없어요. 팀원 훅이 세션을 시작하면 기준 버전이 남아요.</EmptyState>
      )}
      {overview && overview.files.length > 0 && (
        <div className="flex flex-col gap-4 md:flex-row md:items-start">
          <nav aria-label="규칙 파일" className="flex shrink-0 flex-col gap-1 md:w-64">
            {overview.files.map((f) => (
              <button
                key={f.path}
                type="button"
                aria-current={f.path === path ? 'true' : undefined}
                onClick={() => setPath(f.path)}
                className={cn(
                  'flex flex-col items-start gap-1 rounded-md border border-border px-3 py-2 text-left hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none',
                  f.path === path && 'bg-accent',
                )}
              >
                <code className="font-mono text-sm break-all">{f.path}</code>
                <span className="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
                  v{f.latestVersion}
                  {f.pendingCount > 0 && (
                    <SignalNotice kind="unapproved-rule-change" label={`승인 대기 ${f.pendingCount}`} />
                  )}
                </span>
              </button>
            ))}
          </nav>
          <div className="flex min-w-0 flex-1 flex-col gap-3" aria-label="버전 이력">
            {history.map((v) => (
              <article key={v.id} className="flex flex-col gap-2 rounded-lg border border-border bg-card p-3">
                <header className="flex flex-wrap items-center gap-2 text-sm">
                  <strong className="font-mono">v{v.versionNo}</strong>
                  {v.status === 'PENDING' ? (
                    <SignalNotice kind="unapproved-rule-change" label="승인 대기" />
                  ) : (
                    <Badge variant={v.status === 'SUPERSEDED' ? 'outline' : 'secondary'}>
                      {STATUS_LABEL[v.status]}
                    </Badge>
                  )}
                  <span className="text-muted-foreground">
                    {v.memberName ?? '알 수 없는 팀원'} · {formatDateTime(v.occurredAt)}
                  </span>
                  <code className="ml-auto font-mono text-xs text-muted-foreground" title={v.hash}>
                    {v.hash.slice(0, 8)}
                  </code>
                </header>
                {(v.findings?.length ?? 0) > 0 && (
                  <SignalNotice kind="unapproved-rule-change" label="숨은 지시 의심">
                    <p className="mb-1 text-xs">
                      팀원 AI가 따를 수 있는 숨은 문자나 지시가 있어요. 승인 전에 아래 위치를 확인하세요.
                    </p>
                    <RuleFindings findings={v.findings ?? []} />
                  </SignalNotice>
                )}
                {v.approvedAt && (
                  <p className="text-xs text-muted-foreground">
                    승인: {v.approvedByName ?? '알 수 없는 팀원'} · {formatDateTime(v.approvedAt)}
                  </p>
                )}
                {v.status === 'PENDING' && (
                  <div className="flex flex-wrap items-center gap-2">
                    <Button
                      size="sm"
                      onClick={() => approve(v.id)}
                      disabled={blockedReason(v) !== null || approving === v.id}
                      aria-describedby={blockedReason(v) ? `approve-why-${v.id}` : undefined}
                    >
                      승인
                    </Button>
                    {blockedReason(v) && (
                      <span id={`approve-why-${v.id}`} className="text-xs text-muted-foreground">
                        {blockedReason(v)}
                      </span>
                    )}
                  </div>
                )}
                {v.truncated && <p className="text-xs text-muted-foreground">64KB까지만 받았어요.</p>}
                {v.diff.length === 0 ? (
                  <pre className="max-h-64 overflow-auto rounded-md bg-muted p-2 font-mono text-xs whitespace-pre-wrap">
                    {revealInvisible(v.content)}
                  </pre>
                ) : (
                  <pre
                    aria-label={`v${v.versionNo} 차이`}
                    className="max-h-96 overflow-auto rounded-md bg-muted p-2 font-mono text-xs"
                  >
                    {v.diff.map((d, i) => (
                      <div
                        key={i}
                        data-diff={d.kind}
                        className={cn(
                          'whitespace-pre-wrap',
                          d.kind === 'add' && 'bg-signal-check-passed-bg text-signal-check-passed',
                          d.kind === 'del' && 'bg-signal-check-failed-bg text-signal-check-failed',
                          d.kind === 'same' && 'text-muted-foreground',
                        )}
                      >
                        {DIFF_MARK[d.kind]} {revealInvisible(d.text)}
                      </div>
                    ))}
                  </pre>
                )}
              </article>
            ))}
          </div>
        </div>
      )}
    </section>
  );
}
