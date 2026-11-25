import { useEffect, useState } from 'react';
import { api, ApiError } from '@/api';
import { cn } from '@/lib/utils';
import { formatDateTime } from '@/format';
import type { MeResponse, RuleVersion, RulesOverview } from '@/types';
import { EmptyState, ErrorAlert } from './common';
import { SignalNotice } from './SignalNotice';
import { Badge } from '@/components/ui/badge';

interface RulesTabProps {
  me: MeResponse;
  accessKey: string;
  /** 경고 띠의 '변경 보기'로 들어오면 이 파일을 먼저 연다 */
  initialPath?: string | null;
}

const DIFF_MARK = { add: '+', del: '−', same: ' ' } as const;

/** 공용 규칙: 파일별 버전 이력과 앞 버전과의 차이. 팀에서 처음 받은 버전이 기준, 그 뒤 변경은 승인 대기. */
export function RulesTab({ me, accessKey, initialPath }: RulesTabProps) {
  const [overview, setOverview] = useState<RulesOverview | null>(null);
  const [path, setPath] = useState<string | null>(initialPath ?? null);
  const [history, setHistory] = useState<RuleVersion[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api
      .getRules(me.team.id, accessKey)
      .then((o) => {
        setOverview(o);
        setPath((p) => p ?? o.files[0]?.path ?? null);
      })
      .catch((err) => setError(err instanceof ApiError ? err.message : '공용 규칙을 불러오지 못했습니다.'));
  }, [me.team.id, accessKey]);

  useEffect(() => {
    if (!path) return;
    api
      .getRuleHistory(me.team.id, path, accessKey)
      .then(setHistory)
      .catch((err) => setError(err instanceof ApiError ? err.message : '이력을 불러오지 못했습니다.'));
  }, [me.team.id, path, accessKey]);

  return (
    <section aria-labelledby="rules-title" className="flex flex-col gap-4">
      <header className="flex flex-col gap-1">
        <h1 id="rules-title" className="text-xl font-semibold">
          공용 규칙
        </h1>
        <p className="text-sm text-muted-foreground">
          팀원 AI가 읽는 규칙 파일의 바뀐 이력이에요. 팀에서 처음 받은 버전이 기준이고, 그 뒤 변경은 승인 대기로
          보여요.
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
                    <Badge variant="secondary">기준</Badge>
                  )}
                  <span className="text-muted-foreground">
                    {v.memberName ?? '알 수 없는 팀원'} · {formatDateTime(v.occurredAt)}
                  </span>
                  <code className="ml-auto font-mono text-xs text-muted-foreground" title={v.hash}>
                    {v.hash.slice(0, 8)}
                  </code>
                </header>
                {v.truncated && <p className="text-xs text-muted-foreground">64KB까지만 받았어요.</p>}
                {v.status === 'BASELINE' ? (
                  <pre className="max-h-64 overflow-auto rounded-md bg-muted p-2 font-mono text-xs whitespace-pre-wrap">
                    {v.content}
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
                        {DIFF_MARK[d.kind]} {d.text}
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
