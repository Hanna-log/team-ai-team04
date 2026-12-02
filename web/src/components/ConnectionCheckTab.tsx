import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import { eventLabel, formatDateTime } from '../format';
import type { EventView, MeResponse, MemberInfo } from '../types';
import { CircleCheck, Clock } from 'lucide-react';
import { ErrorAlert, HelpLink, Mono } from './common';
import { MemberConnectionList } from './MemberConnectionList';
import { SignalNotice } from './SignalNotice';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table';
import { cn } from '@/lib/utils';

interface ConnectionCheckTabProps {
  me: MeResponse;
  accessKey: string;
  /** 지금 팀원(서버가 거른 목록). 팀 키 화면의 팀원별 연결 상태에 쓴다. */
  members?: MemberInfo[];
  onOpenTeam?: () => void;
}

export function ConnectionCheckTab({ me, accessKey, members = [], onOpenTeam }: ConnectionCheckTabProps) {
  const [memberKeyInput, setMemberKeyInput] = useState('');
  // null: 아직 확인할 키 없음. 빈 문자열: 기록 키 세션 쿠키로 확인.
  const [activeMemberKey, setActiveMemberKey] = useState<string | null>(me.kind === 'MEMBER' ? accessKey : null);
  const [events, setEvents] = useState<EventView[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [checkedOnce, setCheckedOnce] = useState(false);

  const loadRecent = useCallback(async (keyToUse: string) => {
    setLoading(true);
    setError(null);
    try {
      const data = await api.getRecentEvents(keyToUse, 30);
      setEvents(data);
      setCheckedOnce(true);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '최근 이벤트를 불러오지 못했습니다.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (me.kind === 'MEMBER') {
      setActiveMemberKey(accessKey);
      void loadRecent(accessKey);
    }
  }, [me.kind, accessKey, loadRecent]);

  function handleCheckCustomKey(e: FormEvent) {
    e.preventDefault();
    const trimmed = memberKeyInput.trim();
    if (!trimmed) {
      setError('확인할 기록 키(tai_m_...)를 입력해 주세요.');
      return;
    }
    setActiveMemberKey(trimmed);
    void loadRecent(trimmed);
  }

  const connected = events.length > 0;
  const StatusIcon = connected ? CircleCheck : Clock;

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-lg font-semibold">기록 연결 확인</h2>
        </CardTitle>
        {me.kind === 'MEMBER' && <CardDescription>내 기록 키로 도착한 최근 기록 30건이에요.</CardDescription>}
        {activeMemberKey !== null && (
          <CardAction>
            <Button type="button" variant="outline" disabled={loading} onClick={() => loadRecent(activeMemberKey)}>
              {loading ? '불러오는 중…' : '새로고침'}
            </Button>
          </CardAction>
        )}
      </CardHeader>

      <CardContent className="flex flex-col gap-3">
        {me.kind === 'TEAM' && (
          <>
            <MemberConnectionList teamId={me.team.id} members={members} onOpenTeam={onOpenTeam} />
            <details className="rounded-md border border-border px-3 py-2">
              <summary className="cursor-pointer text-sm font-medium">기록 키 하나로 최근 기록 30건 보기</summary>
              <form onSubmit={handleCheckCustomKey} className="mt-2 flex flex-col gap-2 sm:flex-row">
                <Input
                  type="password"
                  aria-label="확인할 기록 키"
                  className="font-mono sm:flex-1"
                  value={memberKeyInput}
                  onChange={(e) => setMemberKeyInput(e.target.value)}
                  placeholder="확인할 기록 키 입력 (tai_m_...)"
                  autoComplete="off"
                />
                <Button type="submit" disabled={loading}>
                  연결 확인
                </Button>
              </form>
            </details>
          </>
        )}

        {error && <ErrorAlert>{error}</ErrorAlert>}

        {checkedOnce && !error && (
          <div
            className={cn(
              'flex items-start gap-2 rounded-md border px-3 py-2 text-sm',
              connected
                ? 'border-signal-check-passed/40 bg-signal-check-passed-bg'
                : 'border-signal-overlap/40 bg-signal-overlap-bg',
            )}
          >
            <StatusIcon
              aria-hidden="true"
              className={cn('mt-0.5 size-4 shrink-0', connected ? 'text-signal-check-passed' : 'text-signal-overlap')}
            />
            <div>
              {connected ? (
                <>
                  <strong>이벤트 수신됨</strong> · 최근 이벤트 {events.length}건이 수신되었습니다. 마지막 수신:{' '}
                  {formatDateTime(events[0].receivedAt)}
                </>
              ) : (
                <>
                  <strong>대기 중</strong> · 아직 이 키로 받은 기록이 없어요. 설정을 마친 뒤 AI나 Git으로 작업을
                  시작해 보세요. <HelpLink doc="getting-started">시작하기 도움말</HelpLink>
                </>
              )}
            </div>
          </div>
        )}

        {events.length > 0 && (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>수신 시각</TableHead>
                <TableHead>이벤트</TableHead>
                <TableHead>세션 ID</TableHead>
                <TableHead>도구 / 대상</TableHead>
                <TableHead>테스트</TableHead>
                <TableHead>원문</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {events.map((ev) => (
                <TableRow key={ev.id}>
                  <TableCell className="font-mono text-sm">{formatDateTime(ev.receivedAt)}</TableCell>
                  <TableCell>
                    <Badge variant="outline">{eventLabel(ev.event)}</Badge>
                  </TableCell>
                  <TableCell className="font-mono text-sm">{ev.sessionId}</TableCell>
                  <TableCell className="whitespace-normal">
                    <div className="flex flex-wrap items-center gap-1">
                      {ev.toolName && <Badge variant="secondary">{ev.toolName}</Badge>}
                      {ev.filePath && <Mono>{ev.filePath}</Mono>}
                      {ev.testCommand && <Mono>{ev.testCommand}</Mono>}
                      {!ev.toolName && !ev.filePath && !ev.testCommand && ev.detail && (
                        <span className="text-sm text-muted-foreground">{ev.detail}</span>
                      )}
                    </div>
                  </TableCell>
                  <TableCell>
                    {ev.testResult === 'passed' && <SignalNotice kind="check-passed" label="통과" />}
                    {ev.testResult === 'failed' && <SignalNotice kind="check-failed" label="실패" />}
                    {!ev.testResult && <span className="text-sm text-muted-foreground">-</span>}
                  </TableCell>
                  <TableCell>
                    {ev.prompt ? (
                      <Badge variant="outline" title={ev.prompt}>
                        공유됨
                      </Badge>
                    ) : (
                      <span className="text-sm text-muted-foreground">미전송</span>
                    )}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </CardContent>
    </Card>
  );
}
