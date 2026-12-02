import { useEffect, useId, useState } from 'react';
import { api, ApiError } from '../api';
import { formatDateTime } from '../format';
import type { AuditAction, AuditEntry, MeResponse } from '../types';
import { EmptyState, ErrorAlert, Mono } from './common';
import { Card, CardAction, CardContent, CardHeader, CardTitle } from '@/components/ui/card';

/** 감사 기록 종류 표시 이름(서버 `AuditLog.Action` 순서). */
export const AUDIT_ACTION_LABELS: Record<AuditAction, string> = {
  KEY_ISSUED: '기록 키 발급',
  KEY_REISSUED: '기록 키 재발급',
  KEY_REVOKED: '기록 키 폐기',
  KEY_FILE_DOWNLOADED: '키 파일 받음',
  TEAM_KEY_REISSUED: '팀 키 재발급',
  MEMBER_ADDED: '팀원 추가',
  MEMBER_REMOVED: '팀원 내보내기',
  MEMBER_AGENT_CHANGED: '팀원 에이전트 바꿈',
  INTEGRATION_KEY_ISSUED: '연동 키 발급',
  INTEGRATION_KEY_REVOKED: '연동 키 폐기',
  INGEST_KEY_ISSUED: '수집 전용 키 발급',
  INGEST_KEY_REVOKED: '수집 전용 키 폐기',
  OBSERVABILITY_CHANGED: '팀 관측 바꿈',
  RULE_APPROVED: '공용 규칙 승인',
  SHARE_PROMPTS_CHANGED: '원문 공유 바꿈',
  LOGIN_LOCKED: '틀린 키 잠금',
  TEAM_EXPORTED: '팀 데이터 내려받기',
  TEAM_DELETION_SCHEDULED: '팀 삭제 예정',
  TEAM_RESTORED: '팀 되살리기',
  PROMPT_RETENTION_CHANGED: '원문 보존 기간 바꿈',
};

const ACTIONS = Object.keys(AUDIT_ACTION_LABELS) as AuditAction[];

function actorLabel(e: AuditEntry): string {
  if (e.actorKind === 'TEAM') return '팀 키';
  if (e.actorKind === 'SYSTEM') return '시스템';
  return e.actorName ?? '팀원';
}

interface AuditLogTabProps {
  me: MeResponse;
  accessKey: string;
}

/** 설정 → 감사 기록(팀 키 전용, ops/01): 최근 순, 종류 거르기, 90일 보관. 키 값은 남기지 않는다. */
export function AuditLogTab({ me, accessKey }: AuditLogTabProps) {
  const [filter, setFilter] = useState<AuditAction | ''>('');
  const [entries, setEntries] = useState<AuditEntry[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const filterId = useId();
  const isTeamAdmin = me.kind === 'TEAM';

  useEffect(() => {
    if (!isTeamAdmin) return;
    let cancelled = false;
    setError(null);
    api
      .getAudit(me.team.id, filter || null, accessKey)
      .then((list) => {
        if (!cancelled) setEntries(Array.isArray(list) ? list : []);
      })
      .catch((err) => {
        if (cancelled) return;
        setEntries([]);
        setError(err instanceof ApiError ? err.message : '감사 기록을 읽지 못했어요.');
      });
    return () => {
      cancelled = true;
    };
  }, [me.team.id, accessKey, filter, isTeamAdmin]);

  if (!isTeamAdmin) {
    return <EmptyState>감사 기록은 팀 키로 들어왔을 때만 볼 수 있어요.</EmptyState>;
  }

  return (
    <Card role="region" aria-label="감사 기록">
      <CardHeader>
        <CardTitle>
          <h2 className="text-lg font-semibold">감사 기록</h2>
        </CardTitle>
        <CardAction>
          <span className="text-sm text-muted-foreground">최근 순 · 90일 보관</span>
        </CardAction>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        <div className="flex flex-wrap items-center gap-2">
          <label htmlFor={filterId} className="text-sm text-foreground-2">
            종류
          </label>
          <select
            id={filterId}
            className="h-8 rounded-lg border border-input bg-transparent px-2.5 text-base focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none dark:bg-input/30"
            value={filter}
            onChange={(e) => setFilter(e.target.value as AuditAction | '')}
          >
            <option value="">전체</option>
            {ACTIONS.map((a) => (
              <option key={a} value={a}>
                {AUDIT_ACTION_LABELS[a]}
              </option>
            ))}
          </select>
        </div>
        {error && <ErrorAlert>{error}</ErrorAlert>}
        {entries === null ? (
          <EmptyState>감사 기록을 읽는 중이에요…</EmptyState>
        ) : entries.length === 0 ? (
          <EmptyState>
            {filter ? '이 종류의 기록이 없어요.' : '아직 남은 기록이 없어요. 키 발급, 팀원 추가 같은 일이 생기면 여기에 남아요.'}
          </EmptyState>
        ) : (
          <ul aria-label="감사 기록 목록" className="flex flex-col">
            {entries.map((e) => (
              <li key={e.id} className="flex flex-col gap-0.5 border-b border-border py-2 last:border-b-0">
                <div className="flex flex-wrap items-baseline justify-between gap-x-3">
                  <span className="font-medium">
                    {AUDIT_ACTION_LABELS[e.action] ?? e.action}
                    {e.target && <span className="font-normal text-foreground-2"> · {e.target}</span>}
                  </span>
                  <time className="font-mono text-sm text-muted-foreground" dateTime={e.at}>
                    {formatDateTime(e.at)}
                  </time>
                </div>
                <div className="flex flex-wrap gap-x-2 text-sm text-muted-foreground">
                  <span>누가: {actorLabel(e)}</span>
                  {e.ipPrefix && (
                    <span>
                      IP <Mono>{e.ipPrefix}</Mono>
                    </span>
                  )}
                  {e.detail && <span className="break-all">{e.detail}</span>}
                </div>
              </li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  );
}
