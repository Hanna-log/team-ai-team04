import { useCallback, useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { agentLabel, eventLabel, formatDateTime, formatShortTime } from '../format';
import type { MeResponse, MemberInfo, SessionDetail, SessionItem } from '../types';

interface TeamTimelineTabProps {
  me: MeResponse;
  accessKey: string;
  members: MemberInfo[];
}

export function TeamTimelineTab({ me, accessKey, members }: TeamTimelineTabProps) {
  const [selectedMemberId, setSelectedMemberId] = useState<string | null>(null);
  const [sessions, setSessions] = useState<SessionItem[]>([]);
  const [selectedSessionPk, setSelectedSessionPk] = useState<string | null>(null);
  const [detail, setDetail] = useState<SessionDetail | null>(null);
  const [loadingList, setLoadingList] = useState(false);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadSessions = useCallback(async () => {
    setLoadingList(true);
    setError(null);
    try {
      const list = await api.listSessions(me.team.id, accessKey, selectedMemberId, 50);
      setSessions(list);
      setSelectedSessionPk((current) => {
        if (current && list.some((s) => s.id === current)) return current;
        return list.length > 0 ? list[0].id : null;
      });
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '세션 목록을 불러오지 못했습니다.');
    } finally {
      setLoadingList(false);
    }
  }, [me.team.id, accessKey, selectedMemberId]);

  useEffect(() => {
    void loadSessions();
  }, [loadSessions]);

  useEffect(() => {
    if (!selectedSessionPk) {
      setDetail(null);
      return;
    }
    let cancelled = false;
    setLoadingDetail(true);
    api
      .getSessionDetail(selectedSessionPk, accessKey)
      .then((res) => {
        if (!cancelled) setDetail(res);
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err instanceof ApiError ? err.message : '세션 상세를 불러오지 못했습니다.');
        }
      })
      .finally(() => {
        if (!cancelled) setLoadingDetail(false);
      });
    return () => {
      cancelled = true;
    };
  }, [selectedSessionPk, accessKey]);

  return (
    <div className="stack-lg">
      <section className="card filter-bar">
        <div className="filter-pills" role="group" aria-label="팀원 필터">
          <button
            type="button"
            className={`pill-btn ${selectedMemberId === null ? 'active' : ''}`}
            onClick={() => setSelectedMemberId(null)}
          >
            전체 팀원
          </button>
          {members.map((m) => (
            <button
              key={m.id}
              type="button"
              className={`pill-btn ${selectedMemberId === m.id ? 'active' : ''}`}
              onClick={() => setSelectedMemberId(m.id)}
            >
              {m.name}
            </button>
          ))}
        </div>
        <button type="button" className="btn btn-secondary btn-sm" onClick={loadSessions} disabled={loadingList}>
          {loadingList ? '갱신 중…' : '새로고침'}
        </button>
      </section>

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      {sessions.length === 0 && !loadingList ? (
        <section className="card">
          <p className="empty-state">
            아직 기록된 세션이 없습니다. 팀원이 <code>.teamai/key</code>를 설정하고 Claude Code를 사용하면 타임라인에
            자동으로 나타납니다.
          </p>
        </section>
      ) : (
        <div className="timeline-layout">
          <section className="session-list" aria-label="세션 목록">
            {sessions.map((s) => {
              const isSelected = s.id === selectedSessionPk;
              return (
                <button
                  key={s.id}
                  type="button"
                  className={`session-card ${isSelected ? 'selected' : ''}`}
                  onClick={() => setSelectedSessionPk(s.id)}
                >
                  <div className="session-card-top">
                    <div className="row-wrap">
                      <strong>{s.memberName}</strong>
                      <span className="badge badge-neutral">{agentLabel(s.agent)}</span>
                      <span className={`badge ${s.closed ? 'badge-muted' : 'badge-info'}`}>
                        {s.closed ? '종료됨' : '진행 중'}
                      </span>
                    </div>
                    <span className="muted-sm">{formatShortTime(s.lastEventAt)}</span>
                  </div>

                  <p className={`session-summary ${s.summary ? '' : 'muted-sm'}`}>
                    {s.summary || '세션 요약 대기 중 (Stop/SessionEnd 시 자동 생성)'}
                  </p>

                  <div className="session-meta">
                    <span>프롬프트 {s.promptCount}회</span>
                    <span>도구 {s.toolCount}회</span>
                    <span>바뀐 파일 {s.changedFiles.length}개</span>
                    {(s.testsPassed > 0 || s.testsFailed > 0) && (
                      <span className="row-wrap">
                        {s.testsPassed > 0 && <span className="badge badge-pass">통과 {s.testsPassed}</span>}
                        {s.testsFailed > 0 && <span className="badge badge-fail">실패 {s.testsFailed}</span>}
                      </span>
                    )}
                  </div>

                  {s.changedFiles.length > 0 && (
                    <div className="file-chips">
                      {s.changedFiles.slice(0, 3).map((path) => (
                        <code key={path} className="file-chip">
                          {path}
                        </code>
                      ))}
                      {s.changedFiles.length > 3 && (
                        <span className="muted-sm">+{s.changedFiles.length - 3}개</span>
                      )}
                    </div>
                  )}
                </button>
              );
            })}
          </section>

          <section className="card detail-panel" aria-label="세션 상세">
            {loadingDetail && !detail ? (
              <p className="empty-state">세션 상세를 불러오는 중입니다…</p>
            ) : !detail ? (
              <p className="empty-state">왼쪽 목록에서 세션을 선택해 주세요.</p>
            ) : (
              <div className="stack">
                <div className="card-head">
                  <div>
                    <div className="row-wrap">
                      <h2>{detail.session.memberName}의 세션</h2>
                      <span className="badge badge-neutral">{agentLabel(detail.session.agent)}</span>
                      {detail.owner && <span className="badge badge-info">내 세션</span>}
                    </div>
                    <div className="mono-sm muted-sm mt-xs">
                      세션 ID: {detail.session.sessionId} · 시작 {formatDateTime(detail.session.startedAt)}
                      {detail.session.endedAt ? ` · 종료 ${formatDateTime(detail.session.endedAt)}` : ''}
                    </div>
                  </div>
                </div>

                <div className="summary-box">
                  <h3>세션 요약</h3>
                  <p className={detail.session.summary ? '' : 'muted-sm'}>
                    {detail.session.summary || '아직 저장된 요약이 없습니다.'}
                  </p>
                </div>

                {detail.events.some((ev) => ev.event === 'UserPromptSubmit') &&
                  !detail.events.some((ev) => Boolean(ev.prompt)) && (
                    <div className="privacy-banner">
                      원문 공유가 꺼져 있어 이 세션의 원문은 저장되지 않았습니다. 요약·바뀐 파일·테스트 결과만 표시됩니다.
                    </div>
                  )}

                <div>
                  <h3>바뀐 파일 ({detail.files.length})</h3>
                  {detail.files.length === 0 ? (
                    <p className="muted-sm">이 세션에서 수정된 파일이 없습니다.</p>
                  ) : (
                    <ul className="clean-list">
                      {detail.files.map((f) => (
                        <li key={f.path} className="list-row">
                          <code className="path-inline">{f.path}</code>
                          <span className="muted-sm">
                            {f.changeCount}회 변경 · {formatShortTime(f.lastChangedAt)}
                          </span>
                        </li>
                      ))}
                    </ul>
                  )}
                </div>

                <div>
                  <h3>테스트 실행 ({detail.testRuns.length})</h3>
                  {detail.testRuns.length === 0 ? (
                    <p className="muted-sm">감지된 테스트 실행 기록이 없습니다.</p>
                  ) : (
                    <ul className="clean-list">
                      {detail.testRuns.map((t, idx) => (
                        <li key={`${t.occurredAt}-${idx}`} className="list-row">
                          <div className="row-wrap">
                            <span className={`badge ${t.result === 'passed' ? 'badge-pass' : 'badge-fail'}`}>
                              {t.result === 'passed' ? '성공' : '실패'}
                            </span>
                            <code className="path-inline">{t.command}</code>
                          </div>
                          <span className="muted-sm">{formatShortTime(t.occurredAt)}</span>
                        </li>
                      ))}
                    </ul>
                  )}
                </div>

                <div>
                  <h3>이벤트 타임라인 ({detail.events.length})</h3>
                  <ol className="event-timeline">
                    {detail.events.map((ev) => (
                      <li key={ev.id} className="timeline-item">
                        <div className="timeline-row">
                          <span className="badge badge-neutral">{eventLabel(ev.event)}</span>
                          {ev.toolName && <span className="badge badge-info">{ev.toolName}</span>}
                          {ev.filePath && <code className="path-inline">{ev.filePath}</code>}
                          {ev.testResult && (
                            <span className={`badge ${ev.testResult === 'passed' ? 'badge-pass' : 'badge-fail'}`}>
                              테스트 {ev.testResult === 'passed' ? '성공' : '실패'}
                            </span>
                          )}
                          {ev.detail && <span className="muted-sm">({ev.detail})</span>}
                          <span className="mono-sm muted-sm ml-auto">{formatShortTime(ev.occurredAt)}</span>
                        </div>
                        {ev.prompt && (
                          <div className="shared-prompt-box">
                            <span className="shared-prompt-label">
                              {detail.session.memberName} 님이 공유한 원문
                            </span>
                            <p>{ev.prompt}</p>
                          </div>
                        )}
                      </li>
                    ))}
                  </ol>
                </div>
              </div>
            )}
          </section>
        </div>
      )}
    </div>
  );
}
