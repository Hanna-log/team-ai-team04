import { useCallback, useEffect, useState } from 'react';
import { api, ApiError } from './api';
import { ConnectScreen } from './components/ConnectScreen';
import { ConnectionCheckTab } from './components/ConnectionCheckTab';
import { TeamManagementTab } from './components/TeamManagementTab';
import { TeamTimelineTab } from './components/TeamTimelineTab';
import type { MeResponse, MemberInfo } from './types';

const STORAGE_KEY = 'teamai_access_key';

type Tab = 'timeline' | 'check' | 'team';

export function App() {
  const [accessKey, setAccessKey] = useState<string>(() => localStorage.getItem(STORAGE_KEY) || '');
  const [me, setMe] = useState<MeResponse | null>(null);
  const [members, setMembers] = useState<MemberInfo[]>([]);
  const [tab, setTab] = useState<Tab>('timeline');
  const [booting, setBooting] = useState<boolean>(() => Boolean(localStorage.getItem(STORAGE_KEY)));
  const [connectError, setConnectError] = useState<string | null>(null);

  const loadSession = useCallback(async (key: string) => {
    const profile = await api.getMe(key);
    const memberList = await api.listMembers(profile.team.id, key);
    localStorage.setItem(STORAGE_KEY, key);
    setAccessKey(key);
    setMe(profile);
    setMembers(memberList);
    setConnectError(null);
    setTab(profile.kind === 'TEAM' && memberList.length === 0 ? 'team' : 'timeline');
  }, []);

  useEffect(() => {
    if (!accessKey) {
      setBooting(false);
      return;
    }
    let cancelled = false;
    loadSession(accessKey)
      .catch((err) => {
        if (cancelled) return;
        localStorage.removeItem(STORAGE_KEY);
        setAccessKey('');
        setMe(null);
        setConnectError(err instanceof ApiError ? err.message : '저장된 키가 유효하지 않습니다.');
      })
      .finally(() => {
        if (!cancelled) setBooting(false);
      });
    return () => {
      cancelled = true;
    };
    // 최초 마운트 시 localStorage에 저장된 키만 검증한다.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const refreshMembers = useCallback(async () => {
    if (!me || !accessKey) return;
    const list = await api.listMembers(me.team.id, accessKey);
    setMembers(list);
  }, [me, accessKey]);

  function handleDisconnect() {
    localStorage.removeItem(STORAGE_KEY);
    setAccessKey('');
    setMe(null);
    setMembers([]);
    setConnectError(null);
  }

  if (booting) {
    return (
      <main className="connect-shell">
        <section className="card">
          <p className="empty-state">연결 정보를 확인하는 중입니다…</p>
        </section>
      </main>
    );
  }

  if (!me) {
    return <ConnectScreen onConnect={loadSession} externalError={connectError} />;
  }

  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="topbar-left">
          <strong className="brand">team-ai</strong>
          <span className="divider">/</span>
          <span className="team-title">{me.team.name}</span>
          <span className={`badge ${me.kind === 'TEAM' ? 'badge-warn' : 'badge-info'}`}>
            {me.kind === 'TEAM' ? '팀 키' : `팀원 · ${me.member?.name ?? ''}`}
          </span>
        </div>

        <nav className="nav-tabs" aria-label="주요 메뉴">
          <button
            type="button"
            className={tab === 'timeline' ? 'active' : ''}
            onClick={() => setTab('timeline')}
          >
            팀 기록
          </button>
          <button
            type="button"
            className={tab === 'check' ? 'active' : ''}
            onClick={() => setTab('check')}
          >
            기록 연결 확인
          </button>
          <button
            type="button"
            className={tab === 'team' ? 'active' : ''}
            onClick={() => setTab('team')}
          >
            팀·키 관리
          </button>
        </nav>

        <button type="button" className="btn btn-ghost btn-sm" onClick={handleDisconnect}>
          키 변경
        </button>
      </header>

      <main className="main-content">
        {tab === 'timeline' && <TeamTimelineTab me={me} accessKey={accessKey} members={members} />}
        {tab === 'check' && <ConnectionCheckTab me={me} accessKey={accessKey} />}
        {tab === 'team' && (
          <TeamManagementTab
            me={me}
            accessKey={accessKey}
            members={members}
            onMembersChanged={refreshMembers}
            onSwitchKey={loadSession}
          />
        )}
      </main>
    </div>
  );
}

export default App;
