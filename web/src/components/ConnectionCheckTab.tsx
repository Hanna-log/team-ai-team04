import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import { eventLabel, formatDateTime } from '../format';
import type { EventView, MeResponse } from '../types';

interface ConnectionCheckTabProps {
  me: MeResponse;
  apiKey: string;
}

export function ConnectionCheckTab({ me, apiKey }: ConnectionCheckTabProps) {
  const [memberKeyInput, setMemberKeyInput] = useState('');
  const [activeMemberKey, setActiveMemberKey] = useState<string>(me.kind === 'MEMBER' ? apiKey : '');
  const [events, setEvents] = useState<EventView[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [checkedOnce, setCheckedOnce] = useState(false);

  const loadRecent = useCallback(async (keyToUse: string) => {
    if (!keyToUse.trim()) return;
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
      setActiveMemberKey(apiKey);
      void loadRecent(apiKey);
    }
  }, [me.kind, apiKey, loadRecent]);

  function handleCheckCustomKey(e: FormEvent) {
    e.preventDefault();
    const trimmed = memberKeyInput.trim();
    if (!trimmed) {
      setError('확인할 팀원 개인 키(tai_m_...)를 입력해 주세요.');
      return;
    }
    setActiveMemberKey(trimmed);
    void loadRecent(trimmed);
  }

  return (
    <div className="stack-lg">
      <section className="card">
        <div className="card-head">
          <div>
            <h2>기록 연결 확인</h2>
            <p className="muted-sm">
              개인 키로 서버에 도착한 최근 이벤트 30건을 확인합니다. 본인 키 조회이므로 원문 전송을 켠 경우 본인
              프롬프트 여부도 함께 표시됩니다.
            </p>
          </div>
          {activeMemberKey && (
            <button
              type="button"
              className="btn btn-secondary"
              disabled={loading}
              onClick={() => loadRecent(activeMemberKey)}
            >
              {loading ? '불러오는 중…' : '새로고침'}
            </button>
          )}
        </div>

        {me.kind === 'TEAM' && (
          <form onSubmit={handleCheckCustomKey} className="inline-form mt-md">
            <input
              type="password"
              value={memberKeyInput}
              onChange={(e) => setMemberKeyInput(e.target.value)}
              placeholder="확인할 팀원 개인 키 입력 (tai_m_...)"
              autoComplete="off"
            />
            <button type="submit" className="btn btn-primary" disabled={loading}>
              연결 확인
            </button>
          </form>
        )}

        {error && (
          <div className="alert alert-error mt-md" role="alert">
            {error}
          </div>
        )}

        {checkedOnce && !error && (
          <div className={`status-banner mt-md ${events.length > 0 ? 'status-ok' : 'status-wait'}`}>
            {events.length > 0 ? (
              <>
                <strong>연결됨</strong> · 최근 이벤트 {events.length}건이 수신되었습니다. 마지막 수신:{' '}
                {formatDateTime(events[0].receivedAt)}
              </>
            ) : (
              <>
                <strong>대기 중</strong> · 아직 이 키로 수신된 이벤트가 없습니다. <code>.teamai/key</code>를 설정한
                뒤 Claude Code에서 작업을 시작해 보세요.
              </>
            )}
          </div>
        )}

        {events.length > 0 && (
          <div className="table-wrap mt-md">
            <table className="data-table">
              <thead>
                <tr>
                  <th>수신 시각</th>
                  <th>이벤트</th>
                  <th>세션 ID</th>
                  <th>도구 / 대상</th>
                  <th>테스트</th>
                  <th>원문</th>
                </tr>
              </thead>
              <tbody>
                {events.map((ev) => (
                  <tr key={ev.id}>
                    <td className="mono-sm">{formatDateTime(ev.receivedAt)}</td>
                    <td>
                      <span className="badge badge-neutral">{eventLabel(ev.event)}</span>
                    </td>
                    <td className="mono-sm">{ev.sessionId}</td>
                    <td>
                      {ev.toolName && <span className="badge badge-info mr-xs">{ev.toolName}</span>}
                      {ev.filePath && <code className="path-inline">{ev.filePath}</code>}
                      {ev.testCommand && <code className="path-inline">{ev.testCommand}</code>}
                      {!ev.toolName && !ev.filePath && !ev.testCommand && ev.detail && (
                        <span className="muted-sm">{ev.detail}</span>
                      )}
                    </td>
                    <td>
                      {ev.testResult === 'passed' && <span className="badge badge-pass">통과</span>}
                      {ev.testResult === 'failed' && <span className="badge badge-fail">실패</span>}
                      {!ev.testResult && <span className="muted-sm">-</span>}
                    </td>
                    <td>
                      {ev.prompt ? (
                        <span className="badge badge-warn" title={ev.prompt}>
                          저장됨(본인 전용)
                        </span>
                      ) : (
                        <span className="muted-sm">미전송</span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
