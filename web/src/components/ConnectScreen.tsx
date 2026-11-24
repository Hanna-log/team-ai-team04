import { useState, type FormEvent } from 'react';
import { api, ApiError } from '../api';
import type { TeamCreated } from '../types';
import { PrivacyNotice } from './PrivacyNotice';

interface ConnectScreenProps {
  onConnect: (key: string) => Promise<void>;
  externalError?: string | null;
}

export function ConnectScreen({ onConnect, externalError }: ConnectScreenProps) {
  const [mode, setMode] = useState<'connect' | 'create'>('connect');
  const [keyInput, setKeyInput] = useState('');
  const [teamName, setTeamName] = useState('');
  const [createdTeam, setCreatedTeam] = useState<TeamCreated | null>(null);
  const [copied, setCopied] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleConnectSubmit(e: FormEvent) {
    e.preventDefault();
    const trimmed = keyInput.trim();
    if (!trimmed) {
      setError('팀 키 또는 기록 키를 입력해 주세요.');
      return;
    }
    setError(null);
    setLoading(true);
    try {
      await onConnect(trimmed);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '키 확인 중 오류가 발생했습니다.');
    } finally {
      setLoading(false);
    }
  }

  async function handleCreateSubmit(e: FormEvent) {
    e.preventDefault();
    const trimmed = teamName.trim();
    if (!trimmed) {
      setError('팀 이름을 입력해 주세요.');
      return;
    }
    setError(null);
    setLoading(true);
    try {
      const created = await api.createTeam(trimmed);
      setCreatedTeam(created);
      setTeamName('');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '팀을 만드는 중 오류가 발생했습니다.');
    } finally {
      setLoading(false);
    }
  }

  async function copyText(text: string) {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch {
      setCopied(false);
    }
  }

  const displayError = error || externalError;

  return (
    <main className="connect-shell">
      <div className="connect-hero">
        <span className="pill-brand">team-ai · 1단계 기록 수집 MVP</span>
        <h1>팀의 코딩 에이전트 작업 기록을 한곳에서</h1>
        <p className="muted">
          별도 앱 설치 없이 저장소의 Claude Code 훅만으로 세션 기록을 모으고, 팀원별 요약·바뀐 파일·테스트 결과를
          확인할 수 있습니다.
        </p>
      </div>

      <section className="card connect-card">
        <div className="segmented" role="tablist" aria-label="접속 방식 선택">
          <button
            type="button"
            role="tab"
            aria-selected={mode === 'connect'}
            className={mode === 'connect' ? 'active' : ''}
            onClick={() => {
              setMode('connect');
              setError(null);
            }}
          >
            키로 들어가기
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={mode === 'create'}
            className={mode === 'create' ? 'active' : ''}
            onClick={() => {
              setMode('create');
              setError(null);
            }}
          >
            새 팀 만들기
          </button>
        </div>

        {displayError && (
          <div className="alert alert-error" role="alert">
            {displayError}
          </div>
        )}

        {mode === 'connect' ? (
          <form key="connect-form" onSubmit={handleConnectSubmit} className="stack">
            <label className="field">
              <span>팀 키 또는 기록 키</span>
              <input
                type="password"
                value={keyInput}
                onChange={(e) => setKeyInput(e.target.value)}
                placeholder="tai_t_... (팀 키) 또는 tai_m_... (기록 키)"
                autoComplete="off"
              />
            </label>
            <p className="help-text">
              팀 키로 들어가면 팀원을 추가하고 기록 키를 발급할 수 있으며, 기록 키로 들어가면 기록 연결 확인과 팀
              타임라인을 볼 수 있습니다.
            </p>
            <button type="submit" className="btn btn-primary" disabled={loading}>
              {loading ? '확인 중…' : '접속하기'}
            </button>
          </form>
        ) : createdTeam ? (
          <div className="stack">
            <div className="alert alert-success">
              <strong>{createdTeam.name}</strong> 팀이 만들어졌습니다. 아래 팀 키는 지금 한 번만 표시되니 안전한 곳에
              보관해 주세요.
            </div>
            <div className="secret-box">
              <div className="secret-label">팀 키 (1회 표시)</div>
              <code className="secret-value">{createdTeam.teamKey}</code>
              <div className="row-actions">
                <button type="button" className="btn btn-secondary" onClick={() => copyText(createdTeam.teamKey)}>
                  {copied ? '복사됨' : '팀 키 복사'}
                </button>
                <button
                  type="button"
                  className="btn btn-primary"
                  onClick={() => onConnect(createdTeam.teamKey)}
                >
                  이 팀 키로 바로 들어가기
                </button>
              </div>
            </div>
          </div>
        ) : (
          <form key="create-form" onSubmit={handleCreateSubmit} className="stack">
            <label className="field">
              <span>팀 이름</span>
              <input
                type="text"
                maxLength={100}
                value={teamName}
                onChange={(e) => setTeamName(e.target.value)}
                placeholder="예: 캡스톤 3팀"
              />
            </label>
            <p className="help-text">
              팀을 만들면 팀원 추가와 기록 키 발급에 쓰는 팀 키(<code>tai_t_...</code>)가 한 번 발급됩니다.
            </p>
            <button type="submit" className="btn btn-primary" disabled={loading}>
              {loading ? '생성 중…' : '팀 만들기'}
            </button>
          </form>
        )}
      </section>

      <PrivacyNotice />
    </main>
  );
}
