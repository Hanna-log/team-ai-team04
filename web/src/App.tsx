import { useCallback, useEffect, useState } from 'react';
import { api, ApiError } from './api';
import { ConnectScreen } from './components/ConnectScreen';
import { ConnectionCheckTab } from './components/ConnectionCheckTab';
import { TeamManagementTab } from './components/TeamManagementTab';
import { TeamTimelineTab } from './components/TeamTimelineTab';
import { PlanBoardTab } from './components/PlanBoardTab';
import { RuleChangeBanner } from './components/RuleChangeBanner';
import { RulesTab } from './components/RulesTab';
import type { MeResponse, MemberInfo, PendingRuleChange } from './types';
import { Activity, History, KanbanSquare, KeyRound, LogOut, Radio, ScrollText } from 'lucide-react';
import { WorkingNowTab } from './components/WorkingNowTab';
import { AppShell, type NavItem } from './components/AppShell';
import { EmptyState } from './components/common';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';

const STORAGE_KEY = 'teamai_access_key';

type Tab = 'now' | 'timeline' | 'board' | 'rules' | 'check' | 'team';

/** 왼쪽 메뉴. 계획판·공용 규칙 화면은 Tab에 id를 더하고 이 배열에 한 줄을 추가한다. */
const NAV_ITEMS: readonly NavItem<Tab>[] = [
  { id: 'now', label: '지금 작업 중', icon: Radio },
  { id: 'timeline', label: '팀 기록', icon: History },
  { id: 'board', label: '계획판', icon: KanbanSquare },
  { id: 'rules', label: '공용 규칙', icon: ScrollText },
  { id: 'check', label: '기록 연결 확인', icon: Activity },
  { id: 'team', label: '팀·키 관리', icon: KeyRound },
];

const LINKABLE_TABS: readonly Tab[] = ['now', 'board', 'rules'];

function linkedTab(): Tab | null {
  const t = new URLSearchParams(window.location.search).get('tab') as Tab | null;
  return t && LINKABLE_TABS.includes(t) ? t : null;
}

export function App() {
  const [accessKey, setAccessKey] = useState<string>(() => localStorage.getItem(STORAGE_KEY) || '');
  const [me, setMe] = useState<MeResponse | null>(null);
  const [members, setMembers] = useState<MemberInfo[]>([]);
  // IntelliJ 확장(`?tab=now`)과 디스코드 알림 링크(`?tab=board`·`?tab=rules`)가 화면을 바로 연다.
  const [tab, setTab] = useState<Tab>(() => linkedTab() ?? 'timeline');
  const [focusSessionPk, setFocusSessionPk] = useState<string | null>(null);
  const [pendingRules, setPendingRules] = useState<PendingRuleChange[]>([]);
  const [rulePath, setRulePath] = useState<string | null>(null);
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
    setTab(profile.kind === 'TEAM' && memberList.length === 0 ? 'team' : linkedTab() ?? 'timeline');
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

  // 승인 대기 규칙 변경: 화면을 옮길 때마다 다시 읽는다(실패하면 띠를 숨긴다).
  useEffect(() => {
    if (!me || !accessKey) return;
    let cancelled = false;
    api
      .getRules(me.team.id, accessKey)
      .then((o) => {
        if (!cancelled) setPendingRules(Array.isArray(o?.pending) ? o.pending : []);
      })
      .catch(() => {
        if (!cancelled) setPendingRules([]);
      });
    return () => {
      cancelled = true;
    };
  }, [me, accessKey, tab]);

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

  function handleNavigate(nextTab: Tab) {
    if (nextTab !== 'timeline') {
      setFocusSessionPk(null);
    }
    if (nextTab === 'rules') {
      setRulePath(null);
    }
    setTab(nextTab);
  }

  function openRule(path: string) {
    setRulePath(path);
    setTab('rules');
  }

  function openSessionFromBoard(sessionPk: string) {
    setFocusSessionPk(sessionPk);
    setTab('timeline');
  }

  if (booting) {
    return (
      <main className="mx-auto flex min-h-screen max-w-2xl flex-col justify-center px-4">
        <EmptyState>연결 정보를 확인하는 중입니다…</EmptyState>
      </main>
    );
  }

  if (!me) {
    return <ConnectScreen onConnect={loadSession} externalError={connectError} />;
  }

  return (
    <AppShell
      navItems={NAV_ITEMS}
      current={tab}
      onNavigate={handleNavigate}
      header={
        <>
          <strong className="font-mono text-lg">team-ai</strong>
          <span className="truncate text-base font-medium">{me.team.name}</span>
          <Badge variant={me.kind === 'TEAM' ? 'default' : 'secondary'}>
            {me.kind === 'TEAM' ? '팀 키' : `팀원 · ${me.member?.name ?? ''}`}
          </Badge>
        </>
      }
      footer={
        <Button type="button" variant="ghost" size="sm" onClick={handleDisconnect}>
          <LogOut aria-hidden="true" />
          키 변경
        </Button>
      }
    >
      {(tab === 'timeline' || tab === 'board') && (
        <RuleChangeBanner pending={pendingRules} onOpen={openRule} />
      )}
      {tab === 'rules' && <RulesTab
          key={rulePath ?? ''}
          me={me}
          accessKey={accessKey}
          initialPath={rulePath}
          onPendingChange={setPendingRules}
        />}
      {tab === 'timeline' && (
        <TeamTimelineTab me={me} accessKey={accessKey} members={members} initialSessionPk={focusSessionPk} />
      )}
      {tab === 'board' && (
        <PlanBoardTab me={me} accessKey={accessKey} members={members} onOpenSession={openSessionFromBoard} />
      )}
      {tab === 'now' && <WorkingNowTab me={me} accessKey={accessKey} />}
      {tab === 'check' &&<ConnectionCheckTab me={me} accessKey={accessKey} />}
      {tab === 'team' && (
        <TeamManagementTab
          me={me}
          accessKey={accessKey}
          members={members}
          onMembersChanged={refreshMembers}
          onSwitchKey={loadSession}
        />
      )}
    </AppShell>
  );
}

export default App;
