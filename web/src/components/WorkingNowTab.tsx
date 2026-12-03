import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { Bot, FileCode, Search, User, CalendarRange } from 'lucide-react';
import { api, ApiError } from '@/api';
import { agentLabel, formatRelative, NO_AI } from '@/format';
import type { MeResponse, MemberInfo, WorkingNow, WorkingNowEntry, WorkingNowWorker, WorkKind } from '@/types';
import { EmptyState, ErrorAlert, Mono } from './common';
import { SignalNotice } from './SignalNotice';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { ToggleGroup, ToggleGroupItem } from '@/components/ui/toggle-group';
import { cn } from '@/lib/utils';

/** 화면을 연 뒤 다시 불러오는 간격 */
export const REFRESH_MS = 30_000;

export const HUMAN_WORK_NOTE =
  'git 명령(커밋, 브랜치 이동, pull) 때 보낸 기록이에요. 그 뒤에 저장만 한 수정은 안 보일 수 있어요.';

type View = 'member' | 'file';

function kindLabel(kind: WorkKind, agent: string | null): string {
  if (kind === 'AI_SESSION') return agent ? agentLabel(agent) : 'AI 세션';
  if (kind === 'HUMAN_WORK') return '직접 작업';
  return '카드 범위만';
}

function KindBadge({ kind, agent }: { kind: WorkKind; agent: string | null }) {
  const Icon = kind === 'AI_SESSION' ? Bot : kind === 'HUMAN_WORK' ? User : CalendarRange;
  return (
    <Badge variant={kind === 'AI_SESSION' ? 'secondary' : 'outline'}>
      <Icon aria-hidden="true" />
      {kindLabel(kind, agent)}
    </Badge>
  );
}

/** "김예준 · Claude Code · #1 로그인 API 만들기 · 12분 전" */
function workerLine(w: WorkingNowWorker, noAi: ReadonlySet<string>): string {
  const parts = [w.memberName, kindLabel(w.kind, w.agent)];
  if (noAi.has(w.memberId)) parts.push(agentLabel(NO_AI));
  if (w.card) parts.push(`#${w.card.number} ${w.card.title}`);
  parts.push(formatRelative(w.lastActiveAt));
  return parts.join(' · ');
}

function PlannedTag() {
  return (
    <Badge variant="outline" className="text-muted-foreground">
      예정 범위
    </Badge>
  );
}

export function WorkingNowTab({
  me,
  accessKey,
  members = [],
}: {
  me: MeResponse;
  accessKey: string;
  /** 팀원 목록: 'AI 안 씀'으로 등록한 팀원 표시용 */
  members?: MemberInfo[];
}) {
  const noAi = useMemo(() => new Set(members.filter((m) => m.agent === NO_AI).map((m) => m.id)), [members]);
  const [data, setData] = useState<WorkingNow | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [view, setView] = useState<View>('member');
  const [query, setQuery] = useState('');
  const searched = useRef('');

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const next = await api.getWorkingNow(me.team.id, accessKey, searched.current || undefined);
      setData(next);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '지금 작업 중 목록을 불러오지 못했습니다.');
    } finally {
      setLoading(false);
    }
  }, [me.team.id, accessKey]);

  useEffect(() => {
    void load();
    const timer = setInterval(() => void load(), REFRESH_MS);
    return () => clearInterval(timer);
  }, [load]);

  function onSearch(e: FormEvent) {
    e.preventDefault();
    searched.current = query.trim();
    void load();
  }

  const lookup = data?.lookup && searched.current ? data.lookup : null;
  const working = lookup?.workers.filter((w) => !w.planned) ?? [];
  const planned = lookup?.workers.filter((w) => w.planned) ?? [];

  return (
    <div className="flex flex-col gap-4">
      <h1 className="text-xl font-semibold">지금 작업 중</h1>
      <Card size="sm">
        <CardContent className="flex flex-col gap-3">
          <form role="search" onSubmit={onSearch} className="flex flex-col gap-1.5">
            <Label htmlFor="working-now-path">이 파일 지금 고쳐도 되나요?</Label>
            <div className="flex gap-2">
              <Input
                id="working-now-path"
                className="font-mono"
                placeholder="src/auth/LoginService.java"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
              />
              <Button type="submit" variant="outline" className="shrink-0 whitespace-nowrap">
                <Search aria-hidden="true" />
                찾기
              </Button>
            </div>
          </form>
          {lookup && (
            <section aria-label="경로 검색 결과" className="flex flex-col gap-2 text-sm">
              <div className="text-muted-foreground">
                <Mono>{lookup.path}</Mono>
              </div>
              {lookup.workers.length === 0 && <p>지금 이 파일을 작업 중인 사람이 없어요.</p>}
              {working.length > 0 && (
                <SignalNotice kind="overlap" label="지금 작업 중">
                  <ul className="flex flex-col gap-0.5">
                    {working.map((w, i) => (
                      <li key={`w-${i}`}>{workerLine(w, noAi)}</li>
                    ))}
                  </ul>
                </SignalNotice>
              )}
              {planned.length > 0 && (
                <div className="rounded-md border border-border px-3 py-2">
                  <strong className="font-semibold">카드 범위에 포함</strong>
                  <ul className="flex flex-col gap-0.5">
                    {planned.map((w, i) => (
                      <li key={`p-${i}`}>{workerLine(w, noAi)}</li>
                    ))}
                  </ul>
                </div>
              )}
            </section>
          )}
        </CardContent>
      </Card>

      <div className="flex flex-wrap items-center justify-between gap-2">
        <ToggleGroup
          aria-label="보기 방식"
          variant="outline"
          size="sm"
          value={[view]}
          onValueChange={(values: unknown[]) => {
            const next = values[0];
            if (next === 'member' || next === 'file') setView(next);
          }}
        >
          <ToggleGroupItem value="member">팀원별</ToggleGroupItem>
          <ToggleGroupItem value="file">파일별</ToggleGroupItem>
        </ToggleGroup>
        <Button type="button" variant="outline" size="sm" onClick={() => void load()} disabled={loading}>
          {loading ? '갱신 중…' : '새로고침'}
        </Button>
      </div>

      {error && <ErrorAlert>{error}</ErrorAlert>}
      {data && data.entries.length === 0 && (
        <EmptyState>지금 작업 중인 팀원이 없어요. 세션이 시작되거나 git 기록이 오면 여기에 보여요.</EmptyState>
      )}
      {data && data.entries.length > 0 && view === 'member' && <MemberView entries={data.entries} noAi={noAi} />}
      {data && data.entries.length > 0 && view === 'file' && <FileView data={data} noAi={noAi} />}
    </div>
  );
}

function MemberView({ entries, noAi }: { entries: WorkingNowEntry[]; noAi: ReadonlySet<string> }) {
  return (
    <ul aria-label="팀원별 작업" className="grid gap-3 md:grid-cols-2">
      {entries.map((e, i) => (
        <li key={`${e.memberId}-${i}`}>
          <Card size="sm">
            <CardHeader>
              <CardTitle className="flex flex-wrap items-center gap-2">
                <span className="shrink-0 whitespace-nowrap">{e.memberName}</span>
                <KindBadge kind={e.kind} agent={e.agent} />
                {noAi.has(e.memberId) && <Badge variant="outline">{agentLabel(NO_AI)}</Badge>}
                <span className="text-xs font-normal text-muted-foreground">{formatRelative(e.lastActiveAt)}</span>
              </CardTitle>
              {e.card && (
                <div className="text-sm text-muted-foreground">
                  <Mono>#{e.card.number}</Mono> {e.card.title}
                </div>
              )}
              {e.kind === 'HUMAN_WORK' && <p className="text-xs text-muted-foreground">{HUMAN_WORK_NOTE}</p>}
            </CardHeader>
            <CardContent>
              <ul className="flex flex-col gap-1 text-sm">
                {e.files.map((f) => (
                  <li key={`${f.planned}-${f.path}`} className="flex flex-wrap items-center gap-2">
                    <FileCode aria-hidden="true" className="size-3.5 shrink-0 text-muted-foreground" />
                    <Mono className="min-w-0 break-all">{f.path}</Mono>
                    {f.planned && <PlannedTag />}
                    {f.overlap && <SignalNotice kind="overlap" />}
                  </li>
                ))}
              </ul>
            </CardContent>
          </Card>
        </li>
      ))}
    </ul>
  );
}

function FileView({ data, noAi }: { data: WorkingNow; noAi: ReadonlySet<string> }) {
  const hasHuman = data.files.some((f) => f.workers.some((w) => w.kind === 'HUMAN_WORK'));
  return (
    <Card size="sm">
      <CardContent className="flex flex-col gap-2">
        {hasHuman && <p className="text-xs text-muted-foreground">직접 작업: {HUMAN_WORK_NOTE}</p>}
        <ul aria-label="파일별 작업" className="flex flex-col divide-y divide-border">
          {data.files.map((f) => (
            <li
              key={`${f.planned}-${f.path}`}
              data-overlap={f.overlap || undefined}
              className={cn(
                'flex flex-col gap-1 px-2 py-2 text-sm',
                f.overlap && 'rounded-md border border-signal-overlap/40 bg-signal-overlap-bg',
              )}
            >
              <div className="flex flex-wrap items-center gap-2">
                <Mono className="break-all">{f.path}</Mono>
                {f.planned && <PlannedTag />}
                {f.overlap && <SignalNotice kind="overlap" />}
              </div>
              <ul className="flex flex-col gap-0.5 text-muted-foreground">
                {f.workers.map((w, i) => (
                  <li key={i}>{workerLine(w, noAi)}</li>
                ))}
              </ul>
            </li>
          ))}
        </ul>
      </CardContent>
    </Card>
  );
}
