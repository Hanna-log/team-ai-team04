import { useEffect, useState, type FormEvent } from 'react';
import { api } from '../api';
import type { ObservabilitySettings, ObservabilityView } from '../types';
import { EmptyState, ErrorAlert, SecretBox } from './common';
import { Button } from './ui/button';
import { Card, CardContent, CardHeader, CardTitle } from './ui/card';
import { Input } from './ui/input';
import { Label } from './ui/label';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from './ui/table';

const selectStyle = 'h-8 rounded-lg border border-input bg-transparent px-2.5 focus-visible:ring-3 focus-visible:ring-ring/50';

export function ObservabilityCard({ teamId, accessKey, canManage }: {
  teamId: string;
  accessKey: string;
  canManage: boolean;
}) {
  const [view, setView] = useState<ObservabilityView | null>(null);
  const [draft, setDraft] = useState<ObservabilitySettings>({ mode: 'OFF' });
  const [secret, setSecret] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let current = true;
    api.observability(teamId, accessKey).then((next) => {
      if (current) {
        setView(next);
        setDraft(next.settings);
      }
    }).catch((err: Error) => {
      if (current) setError(err.message);
    });
    return () => { current = false; };
  }, [teamId, accessKey]);

  async function update(action: () => Promise<unknown>, resetDraft = false) {
    setBusy(true);
    setError(null);
    try {
      await action();
      const next = await api.observability(teamId, accessKey);
      setView(next);
      if (resetDraft) setDraft(next.settings);
    } catch (err) {
      setError(err instanceof Error ? err.message : '관측 요청에 실패했습니다.');
    } finally {
      setBusy(false);
    }
  }

  function save(event: FormEvent) {
    event.preventDefault();
    void update(async () => {
      await api.configureObservability(teamId, draft, accessKey);
      if (draft.mode !== 'BASIC') setSecret(null);
    }, true);
  }

  if (!view?.enabled && !error) return null;
  const settings = view?.settings;
  return (
    <Card role="region" aria-label="팀 관측">
      <CardHeader><CardTitle><h2 className="text-lg font-semibold">팀 관측</h2></CardTitle></CardHeader>
      <CardContent className="flex flex-col gap-4">
        {error && <ErrorAlert>{error}</ErrorAlert>}
        {canManage && view?.enabled && (
          <form className="flex flex-wrap items-end gap-3" onSubmit={save}>
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="observe-mode">관측 모드</Label>
              <select id="observe-mode" className={selectStyle} value={draft.mode} disabled={busy}
                onChange={(e) => {
                  const mode = e.target.value as ObservabilitySettings['mode'];
                  setDraft(mode === 'EXTERNAL' ? { mode, provider: 'GRAFANA', dashboardUrl: '' } : { mode });
                }}>
                <option value="OFF">끔</option>
                <option value="BASIC">기본 제공</option>
                <option value="EXTERNAL">자체 도구 연결</option>
              </select>
            </div>
            {draft.mode === 'EXTERNAL' && (
              <>
                <div className="flex flex-col gap-1.5">
                  <Label htmlFor="observe-provider">도구</Label>
                  <select id="observe-provider" className={selectStyle} value={draft.provider ?? "GRAFANA"} disabled={busy}
                    onChange={(e) => setDraft({ ...draft, provider: e.target.value as ObservabilitySettings['provider'] })}>
                    <option value="GRAFANA">Grafana</option>
                    <option value="DATADOG">Datadog</option>
                  </select>
                </div>
                <div className="flex min-w-48 grow flex-col gap-1.5">
                  <Label htmlFor="observe-url">대시보드 HTTPS 주소</Label>
                  <Input id="observe-url" type="url" required maxLength={2048} disabled={busy}
                    value={draft.dashboardUrl ?? ''}
                    onChange={(e) => setDraft({ ...draft, dashboardUrl: e.target.value })} />
                </div>
              </>
            )}
            <Button type="submit" disabled={busy}>관측 설정 저장</Button>
          </form>
        )}
        {settings?.mode === 'OFF' && !canManage && <EmptyState>관측이 꺼져 있습니다.</EmptyState>}
        {settings?.mode === 'EXTERNAL' && settings.dashboardUrl && /^https:\/\//i.test(settings.dashboardUrl) && (
          <a className="self-start text-primary underline" href={settings.dashboardUrl}
            target="_blank" rel="noreferrer">
            {settings.provider === 'GRAFANA' ? 'Grafana' : 'Datadog'} 대시보드 열기
          </a>
        )}
        {settings?.mode === 'BASIC' && view && (
          <>
            {canManage && (
              <div className="flex flex-wrap gap-2">
                <Button type="button" variant="outline" disabled={busy} onClick={() => {
                  if (view.keyActive && !window.confirm('기존 수집 전용 키를 폐기하고 새 키를 발급할까요?')) return;
                  void update(async () => setSecret((await api.issueObservabilityKey(teamId, accessKey)).key));
                }}>{view.keyActive ? '수집 전용 키 재발급' : '수집 전용 키 발급'}</Button>
                {view.keyActive && (
                  <Button type="button" variant="outline" disabled={busy} onClick={() => {
                    if (!window.confirm('수집 전용 키를 폐기할까요?')) return;
                    void update(async () => {
                      await api.revokeObservabilityKey(teamId, accessKey);
                      setSecret(null);
                    });
                  }}>수집 전용 키 폐기</Button>
                )}
              </div>
            )}
            {canManage && secret && <SecretBox label="수집 전용 키 (1회 표시)" value={secret}
              actions={<Button type="button" variant="ghost" onClick={() => setSecret(null)}>닫기</Button>} />}
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="font-semibold">최근 1시간 앱 지표</h3>
              <Button type="button" variant="outline" size="sm" disabled={busy}
                onClick={() => void update(async () => {})}>지표 새로고침</Button>
            </div>
            {view.points.length === 0 ? <EmptyState>최근 1시간에 수집된 구간이 없습니다.</EmptyState> : (
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>30초 구간 시작</TableHead><TableHead>요청 수</TableHead>
                    <TableHead>5xx 수</TableHead><TableHead>근사 p95</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {view.points.slice().reverse().map((point) => (
                    <TableRow key={point.startSecond}>
                      <TableCell>{new Date(point.startSecond * 1000).toLocaleTimeString('ko-KR')}</TableCell>
                      <TableCell>{point.requests.toLocaleString('ko-KR')}</TableCell>
                      <TableCell>{point.errors.toLocaleString('ko-KR')}</TableCell>
                      <TableCell>{point.p95Overflow ? '5000ms 초과' : point.p95Millis == null ? '자료 없음' : `${point.p95Millis}ms`}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            )}
          </>
        )}
      </CardContent>
    </Card>
  );
}
