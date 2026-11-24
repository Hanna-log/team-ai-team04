import { useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import { agentLabel, formatShortTime } from '../format';
import type { AgentType, IssuedKey, MeResponse, MemberInfo } from '../types';
import { PrivacyNotice } from './PrivacyNotice';

interface TeamManagementTabProps {
  me: MeResponse;
  accessKey: string;
  members: MemberInfo[];
  onMembersChanged: () => Promise<void>;
  onSwitchKey: (newKey: string) => Promise<void>;
}

export function TeamManagementTab({
  me,
  accessKey,
  members,
  onMembersChanged,
  onSwitchKey,
}: TeamManagementTabProps) {
  const [name, setName] = useState('');
  const [agent, setAgent] = useState<AgentType>('claude-code');
  const [issued, setIssued] = useState<IssuedKey | null>(null);
  const [busyMemberId, setBusyMemberId] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const isTeamAdmin = me.kind === 'TEAM';

  async function handleAddMember(e: FormEvent) {
    e.preventDefault();
    const trimmed = name.trim();
    if (!trimmed) {
      setError('팀원 이름을 입력해 주세요.');
      return;
    }
    setError(null);
    setSubmitting(true);
    try {
      const added = await api.addMember(me.team.id, trimmed, agent, accessKey);
      setName('');
      await onMembersChanged();
      // 팀원 추가 직후 바로 기록 키를 발급해 한 화면에서 연결 안내까지 보여준다.
      const keyResult = await api.issueKey(me.team.id, added.id, accessKey);
      setIssued(keyResult);
      await onMembersChanged();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '팀원 추가에 실패했습니다.');
    } finally {
      setSubmitting(false);
    }
  }

  async function handleIssueKey(memberId: string) {
    setError(null);
    setBusyMemberId(memberId);
    try {
      const keyResult = await api.issueKey(me.team.id, memberId, accessKey);
      setIssued(keyResult);
      await onMembersChanged();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '키 발급에 실패했습니다.');
    } finally {
      setBusyMemberId(null);
    }
  }

  async function copy(id: string, value: string) {
    try {
      await navigator.clipboard.writeText(value);
      setCopiedId(id);
      setTimeout(() => setCopiedId((prev) => (prev === id ? null : prev)), 1800);
    } catch {
      setCopiedId(null);
    }
  }

  const setupCommand = issued
    ? `mkdir -p .teamai && printf '%s\\n' '${issued.key}' > .teamai/key`
    : "mkdir -p .teamai && printf '%s\\n' '<발급받은_기록_키>' > .teamai/key";

  return (
    <div className="stack-lg">
      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      {issued && (
        <section className="card highlight-card" aria-label="발급된 기록 키 및 연결 안내">
          <div className="card-head">
            <div>
              <span className="badge badge-warn">1회만 표시</span>
              <h2>{issued.memberName} 님의 기록 키가 발급되었습니다</h2>
            </div>
            <button type="button" className="btn btn-ghost" onClick={() => setIssued(null)}>
              닫기
            </button>
          </div>
          <p className="muted">
            서버에는 이 키의 SHA-256 해시만 저장되므로 창을 닫으면 다시 볼 수 없습니다. 기존 키가 있었다면 즉시
            폐기됩니다.
          </p>

          <div className="secret-box">
            <div className="secret-label">기록 키</div>
            <code className="secret-value">{issued.key}</code>
            <div className="row-actions">
              <button type="button" className="btn btn-secondary" onClick={() => copy('raw-key', issued.key)}>
                {copiedId === 'raw-key' ? '복사됨' : '키 복사'}
              </button>
              <button
                type="button"
                className="btn btn-ghost"
                onClick={() => onSwitchKey(issued.key)}
              >
                이 기록 키로 화면 전환
              </button>
            </div>
          </div>

          <div className="setup-steps">
            <h3>프로젝트 저장소에 연결하는 방법</h3>
            <ol>
              <li>
                프로젝트 루트에서 아래 명령을 실행해 <code>.teamai/key</code> 파일에 키를 저장합니다. (
                <code>.teamai/key</code>는 <code>.gitignore</code>에 포함되어 커밋되지 않습니다.)
                <div className="code-block">
                  <code>{setupCommand}</code>
                  <button type="button" className="btn btn-xs" onClick={() => copy('cmd', setupCommand)}>
                    {copiedId === 'cmd' ? '복사됨' : '복사'}
                  </button>
                </div>
              </li>
              <li>
                서버 주소가 <code>http://localhost:8080</code>이 아니거나 원문 공유·세션 요약 옵션을 바꾸려면
                <code>.teamai/local.json</code>에 선택 설정을 넣습니다.
                <pre className="code-pre">{`{
  "serverUrl": "http://localhost:8080",
  "sharePrompts": false,
  "summary": true
}`}</pre>
              </li>
              <li>
                이제 평소처럼 Claude Code를 실행하면 커밋된 <code>.claude/settings.json</code> 훅이 자동으로 작업
                기록을 전송합니다.
              </li>
            </ol>
          </div>

          <PrivacyNotice compact />
        </section>
      )}

      <div className="two-col">
        <section className="card">
          <div className="card-head">
            <h2>팀원 목록 ({members.length}명)</h2>
            <span className="muted-sm">팀: {me.team.name}</span>
          </div>

          {members.length === 0 ? (
            <p className="empty-state">아직 등록된 팀원이 없습니다. 오른쪽에서 첫 팀원을 추가해 주세요.</p>
          ) : (
            <div className="table-wrap">
              <table className="data-table">
                <thead>
                  <tr>
                    <th>이름</th>
                    <th>에이전트</th>
                    <th>기록 키 상태</th>
                    {isTeamAdmin && <th>관리</th>}
                  </tr>
                </thead>
                <tbody>
                  {members.map((m) => (
                    <tr key={m.id}>
                      <td>
                        <strong>{m.name}</strong>
                        {me.member?.id === m.id && <span className="badge badge-info ml-xs">나</span>}
                      </td>
                      <td>
                        <span className="badge badge-neutral">{agentLabel(m.agent)}</span>
                      </td>
                      <td>
                        {m.keyPrefix ? (
                          <span className="mono-sm">
                            {m.keyPrefix}… <span className="muted-sm">({formatShortTime(m.keyIssuedAt)})</span>
                          </span>
                        ) : (
                          <span className="muted-sm">미발급</span>
                        )}
                      </td>
                      {isTeamAdmin && (
                        <td>
                          <button
                            type="button"
                            className="btn btn-secondary btn-sm"
                            disabled={busyMemberId === m.id}
                            onClick={() => handleIssueKey(m.id)}
                          >
                            {busyMemberId === m.id ? '발급 중…' : m.keyPrefix ? '키 재발급' : '키 발급'}
                          </button>
                        </td>
                      )}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>

        <section className="card">
          {isTeamAdmin ? (
            <>
              <h2>팀원 추가 및 기록 키 발급</h2>
              <p className="muted-sm">
                팀원을 추가하면 기록 키가 즉시 발급되며, 위 안내 영역에서 <code>.teamai/key</code> 설정 방법까지 한
                번에 확인할 수 있습니다.
              </p>
              <form onSubmit={handleAddMember} className="stack mt-md">
                <label className="field">
                  <span>팀원 이름</span>
                  <input
                    type="text"
                    maxLength={50}
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    placeholder="예: 김민수"
                  />
                </label>
                <label className="field">
                  <span>사용 에이전트</span>
                  <select value={agent} onChange={(e) => setAgent(e.target.value as AgentType)}>
                    <option value="claude-code">Claude Code (1단계 지원)</option>
                    <option value="codex">Codex (2단계 예정)</option>
                    <option value="antigravity">Antigravity (2단계 예정)</option>
                  </select>
                </label>
                <button type="submit" className="btn btn-primary" disabled={submitting}>
                  {submitting ? '추가 및 키 발급 중…' : '팀원 추가하고 키 발급'}
                </button>
              </form>
            </>
          ) : (
            <>
              <h2>내 훅 연결 방법</h2>
              <p className="muted-sm">
                현재 기록 키로 접속 중입니다. 팀원 추가와 키 재발급은 팀 키(<code>tai_t_...</code>)로 접속한
                경우에만 수행할 수 있습니다.
              </p>
              <div className="setup-steps mt-md">
                <ol>
                  <li>
                    저장소 루트에서 <code>.teamai/key</code> 파일에 발급받은 기록 키를 저장합니다.
                    <div className="code-block">
                      <code>{setupCommand}</code>
                      <button type="button" className="btn btn-xs" onClick={() => copy('member-cmd', setupCommand)}>
                        {copiedId === 'member-cmd' ? '복사됨' : '복사'}
                      </button>
                    </div>
                  </li>
                  <li>
                    <code>.teamai/key</code> 파일 대신 환경 변수 <code>TEAMAI_KEY</code>로 넣어도 동작합니다.
                  </li>
                </ol>
              </div>
            </>
          )}
        </section>
      </div>

      {!issued && <PrivacyNotice compact />}
    </div>
  );
}
