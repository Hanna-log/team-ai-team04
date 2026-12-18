import { useEffect, useState } from 'react';
import { CircleCheck, CircleDashed, CircleX, RefreshCw } from 'lucide-react';
import { api } from '../api';
import { agentLabel, formatActivityTime, formatDateTime, formatRelative, isDayOnly } from '../format';
import { currentKeyFileSetupCommand, keyFileName, keyFilePaths } from '../setupCommand';
import type { MemberInfo, RecordStatus } from '../types';
import { EmptyState, ErrorAlert, HelpLink, KitOutdatedBadge } from './common';
import { Button } from '@/components/ui/button';
import { cn } from '@/lib/utils';

/** 이만큼 실제 기록이 없으면 '오래 조용함'으로 본다. */
const QUIET_DAYS = 7;

export type ConnectionState = 'ok' | 'none' | 'diagnostic-only' | 'waiting' | 'quiet';

const STATE_TEXT: Record<ConnectionState, string> = {
  ok: '연결됨',
  none: '기록 없음',
  'diagnostic-only': '진단만 도착',
  waiting: '진단 뒤 새 기록 없음',
  quiet: `${QUIET_DAYS}일 넘게 기록 없음`,
};

function latest(times: (string | null)[]): string | null {
  return times.filter((t): t is string => !!t).sort().at(-1) ?? null;
}

/** 팀원 한 명의 연결 상태. 실제 기록(Git·IntelliJ·AI)이 최근 진단보다 뒤에 있고 {@link QUIET_DAYS}일 안이면 '연결됨'. */
export function connectionState(record: RecordStatus, now: number = Date.now()): ConnectionState {
  const actual = latest([record.gitAt, record.intellijAt, record.aiAt]);
  if (!actual) return record.diagnosticAt ? 'diagnostic-only' : 'none';
  if (record.diagnosticAt && actual.replace(/Z$/, '') < record.diagnosticAt.replace(/Z$/, '')) return 'waiting';
  if (now - Date.parse(actual) > QUIET_DAYS * 24 * 3600 * 1000) return 'quiet';
  return 'ok';
}

/** 받은 신호로 본 도구: 등록한 AI 도구(AI 기록이 있을 때), Git, IntelliJ. */
export function connectionTools(record: RecordStatus, member: MemberInfo | undefined): string[] {
  const tools: string[] = [];
  if (record.aiAt) tools.push(member ? agentLabel(member.agent) : 'AI');
  if (record.gitAt) tools.push('Git');
  if (record.intellijAt) tools.push('IntelliJ');
  return tools;
}

function StateMark({ state }: { state: ConnectionState }) {
  const Icon = state === 'ok' ? CircleCheck : state === 'none' ? CircleX : CircleDashed;
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1 rounded-full border px-2 text-sm font-medium',
        state === 'ok'
          ? 'border-signal-check-passed-border bg-signal-check-passed-bg text-signal-check-passed'
          : 'border-signal-overlap-border bg-signal-overlap-bg text-signal-overlap',
      )}
    >
      <Icon aria-hidden="true" className="size-3.5" />
      {STATE_TEXT[state]}
    </span>
  );
}

/**
 * 팀원별 연결 상태 한눈에(팀 키 화면): 상태, 마지막 기록, 도구. 문제 있는 팀원 줄에는 '다시 설정 명령 복사'가 붙는다. 서버가 지금 팀원만
 * 돌려준다(나간 팀원은 팀·키 관리의 접힌 목록에만).
 */
export function MemberConnectionList({
  teamId,
  members,
  onOpenTeam,
}: {
  teamId: string;
  /** 지금 팀원(이름·도구 표시용) */
  members: MemberInfo[];
  onOpenTeam?: () => void;
}) {
  const [records, setRecords] = useState<RecordStatus[] | 'failed' | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [copied, setCopied] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    api
      .recordStatus(teamId)
      .then((list) => {
        if (!Array.isArray(list)) throw new Error('invalid');
        if (active) setRecords(list);
      })
      .catch(() => {
        if (active) setRecords('failed');
      });
    return () => {
      active = false;
    };
  }, [teamId, attempt]);

  async function copySetup(member: MemberInfo) {
    try {
      await navigator.clipboard.writeText(currentKeyFileSetupCommand(keyFilePaths(keyFileName(member.name)).unix));
      setCopied(member.id);
    } catch {
      setCopied(null);
    }
  }

  return (
    <section aria-label="팀원별 연결 상태" className="flex flex-col gap-2">
      <div className="flex items-center justify-between gap-2">
        <h3 className="text-base font-semibold">팀원별 연결 상태</h3>
        <Button
          type="button"
          variant="outline"
          size="sm"
          disabled={records === null}
          onClick={() => {
            setRecords(null);
            setAttempt((n) => n + 1);
          }}
        >
          <RefreshCw aria-hidden="true" />
          새로고침
        </Button>
      </div>
      <div aria-live="polite">
        {records === null ? (
          <p className="text-sm text-muted-foreground">연결 상태를 확인하는 중…</p>
        ) : records === 'failed' ? (
          <ErrorAlert>연결 상태를 확인하지 못했어요. 새로고침을 눌러 다시 시도해 주세요.</ErrorAlert>
        ) : records.length === 0 ? (
          <EmptyState>
            아직 팀원이 없어요.{' '}
            {onOpenTeam ? (
              <button type="button" className="text-emphasis underline underline-offset-2" onClick={onOpenTeam}>
                팀·키 관리에서 팀원 추가
              </button>
            ) : (
              <HelpLink doc="team-keys">팀원 추가 도움말</HelpLink>
            )}
          </EmptyState>
        ) : (
          <ul className="flex flex-col divide-y divide-border rounded-lg border border-border bg-card">
            {records.map((record) => {
              const member = members.find((m) => m.id === record.memberId);
              const state = connectionState(record);
              const last = latest([record.gitAt, record.intellijAt, record.aiAt, record.diagnosticAt]);
              const tools = connectionTools(record, member);
              const name = member?.name ?? '팀원';
              return (
                <li key={record.memberId} className="flex flex-wrap items-center gap-x-3 gap-y-1.5 px-3 py-2.5">
                  <strong className="min-w-16 text-base">
                    {name}
                    {member?.kitOutdated && <KitOutdatedBadge version={member.kitVersion} />}
                  </strong>
                  <StateMark state={state} />
                  <span className="text-sm text-muted-foreground">
                    마지막 기록{' '}
                    {last ? (
                      <time dateTime={last} title={isDayOnly(last) ? undefined : formatDateTime(last)} className="tabular-nums">
                        {isDayOnly(last) ? formatActivityTime(last) : formatRelative(last)}
                      </time>
                    ) : (
                      '없음'
                    )}
                    {' · '}도구 {tools.length > 0 ? tools.join(', ') : '없음'}
                    {/* AI 안 씀으로 등록한 팀원: AI 기록이 없는 게 정상이라고 알려 준다. */}
                    {member?.agent === 'none' && ` · ${agentLabel('none')}`}
                    {/* 키트 버전(ops/01): 훅이 이벤트마다 싣는다. 옛 키트는 버전을 보내지 않는다. */}
                    {member?.kitVersion && (
                      <>
                        {' · '}키트 <span className="font-mono">{member.kitVersion}</span>
                      </>
                    )}
                  </span>
                  {state !== 'ok' && member && (
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      className="sm:ml-auto"
                      aria-label={`${name} 다시 설정 명령 복사`}
                      onClick={() => void copySetup(member)}
                    >
                      {copied === member.id ? '복사됨' : '다시 설정 명령 복사'}
                    </Button>
                  )}
                </li>
              );
            })}
          </ul>
        )}
      </div>
      {records !== null && records !== 'failed' && records.some((r) => connectionState(r) !== 'ok') && (
        <p className="text-sm text-muted-foreground">
          복사한 명령은 키 파일(<code className="font-mono">teamai-key-이름.txt</code>)로 설정해요. 키를 잃어버렸다면{' '}
          {onOpenTeam ? (
            <button type="button" className="text-emphasis underline underline-offset-2" onClick={onOpenTeam}>
              팀·키 관리
            </button>
          ) : (
            '팀·키 관리'
          )}
          에서 키를 다시 발급해 함께 보내 주세요.
        </p>
      )}
    </section>
  );
}
