import { useCallback, useEffect, useState } from 'react';
import { api, ApiError } from './api';
import { ConnectScreen } from './components/ConnectScreen';
import { GettingStartedTab } from './components/GettingStartedTab';
import { ConnectionCheckTab } from './components/ConnectionCheckTab';
import { TeamManagementTab } from './components/TeamManagementTab';
import { TeamTimelineTab } from './components/TeamTimelineTab';
import { PlanBoardTab } from './components/PlanBoardTab';
import { RuleChangeBanner } from './components/RuleChangeBanner';
import { RulesTab } from './components/RulesTab';
import { HelpTab } from './components/HelpTab';
import type { MeResponse, MemberInfo, PendingRuleChange } from './types';
import { Activity, BookOpen, History, KanbanSquare, KeyRound, LifeBuoy, LogOut, Radio, ScrollText } from 'lucide-react';
import { WorkingNowTab } from './components/WorkingNowTab';
import { AppShell, type NavItem } from './components/AppShell';
import { EmptyState, ErrorAlert } from './components/common';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';

/** 예전 버전이 키를 두던 자리. 지금은 읽어서 세션으로 바꾸고 지우기만 한다. */
const LEGACY_STORAGE_KEY = 'teamai_access_key';

type Tab = 'start' | 'now' | 'timeline' | 'board' | 'rules' | 'check' | 'team' | 'help';

/** 왼쪽 메뉴. 계획판·공용 규칙 화면은 Tab에 id를 더하고 이 배열에 한 줄을 추가한다. */
const NAV_ITEMS: readonly NavItem<Tab>[] = [
  { id: 'start', label: '시작하기', icon: BookOpen },
  { id: 'now', label: '지금 작업 중', icon: Radio },
  { id: 'timeline', label: '팀 기록', icon: History },
  { id: 'board', label: '계획판', icon: KanbanSquare },
  { id: 'rules', label: '공용 규칙', icon: ScrollText },
  { id: 'check', label: '기록 연결 확인', icon: Activity },
  { id: 'team', label: '팀·키 관리', icon: KeyRound },
  { id: 'help', label: '도움말·자료실', icon: LifeBuoy },
];

const LINKABLE_TABS: readonly Tab[] = ['start', 'now', 'board', 'rules', 'help'];

/** 도움말 링크(`?tab=help&doc=<slug>`)가 바로 열 문서 */
function linkedDoc(): string | null {
  return new URLSearchParams(window.location.search).get('doc');
}

function linkedTab(): Tab | null {
  const t = new URLSearchParams(window.location.search).get('tab') as Tab | null;
  return t && LINKABLE_TABS.includes(t) ? t : null;
}

/** 예전 버전이 localStorage에 남긴 키를 꺼내고 바로 지운다(한 번만 세션으로 바꾼다). */
function takeLegacyKey(): string | null {
  try {
    const legacy = localStorage.getItem(LEGACY_STORAGE_KEY);
    localStorage.removeItem(LEGACY_STORAGE_KEY);
    return legacy && legacy.trim() ? legacy : null;
  } catch {
    return null;
  }
}

export function App() {
  // 키는 브라우저 어디에도 두지 않는다. 화면의 API 호출은 세션 쿠키로 들어간다(ADR 0013).
  const accessKey = '';
  const [me, setMe] = useState<MeResponse | null>(null);
  const [members, setMembers] = useState<MemberInfo[]>([]);
  // IntelliJ 확장(`?tab=now`)과 디스코드 알림 링크(`?tab=board`·`?tab=rules`)가 화면을 바로 연다.
  const [tab, setTab] = useState<Tab>(() => linkedTab() ?? 'timeline');
  const [focusSessionPk, setFocusSessionPk] = useState<string | null>(null);
  const [pendingRules, setPendingRules] = useState<PendingRuleChange[]>([]);
  const [rulePath, setRulePath] = useState<string | null>(null);
  const [booting, setBooting] = useState<boolean>(true);
  const [connectError, setConnectError] = useState<string | null>(null);
  const [loggingOut, setLoggingOut] = useState(false);
  const [logoutError, setLogoutError] = useState<string | null>(null);

  /** 세션 쿠키로 내 정보와 팀원 목록을 읽는다. */
  const enter = useCallback(async () => {
    const profile = await api.getMe('');
    const memberList = await api.listMembers(profile.team.id, '');
    setMe(profile);
    setMembers(memberList);
    setConnectError(null);
    setTab(linkedTab() ?? (profile.kind === 'TEAM' && memberList.length === 0 ? 'team' : 'timeline'));
  }, []);

  /** 키를 넣어 로그인한다. 키는 서버에 한 번 보내고 저장하지 않는다. */
  const loadSession = useCallback(
    async (key: string) => {
      await api.login(key);
      await enter();
    },
    [enter],
  );

  useEffect(() => {
    let cancelled = false;
    const legacy = takeLegacyKey();
    (async () => {
      let legacyError: string | null = null;
      if (legacy) {
        try {
          await api.login(legacy);
        } catch (err) {
          legacyError = err instanceof ApiError ? err.message : '저장된 키가 유효하지 않습니다.';
        }
      }
      try {
        await enter();
      } catch (err) {
        if (cancelled) return;
        setMe(null);
        // 쿠키가 없거나 끝난 세션(401)이면 조용히 키 입력 화면을 보인다.
        if (legacyError) setConnectError(legacyError);
        else if (err instanceof ApiError && err.status !== 401) setConnectError(err.message);
      }
    })().finally(() => {
      if (!cancelled) setBooting(false);
    });
    return () => {
      cancelled = true;
    };
  }, [enter]);

  // 승인 대기 규칙 변경: 화면을 옮길 때마다 다시 읽는다(실패하면 띠를 숨긴다).
  useEffect(() => {
    if (!me) return;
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
    if (!me) return;
    const list = await api.listMembers(me.team.id, accessKey);
    setMembers(list);
  }, [me, accessKey]);

  async function handleDisconnect() {
    setLoggingOut(true);
    setLogoutError(null);
    try {
      await api.logout();
      setMe(null);
      setMembers([]);
      setConnectError(null);
    } catch {
      setLogoutError('로그아웃에 실패했습니다. 다시 시도해 주세요.');
    } finally {
      setLoggingOut(false);
    }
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
        <Button type="button" variant="ghost" size="sm" disabled={loggingOut} onClick={handleDisconnect}>
          <LogOut aria-hidden="true" />
          키 변경(로그아웃)
        </Button>
      }
    >
      {logoutError && <ErrorAlert>{logoutError}</ErrorAlert>}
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
      {tab === 'start' && (
        <GettingStartedTab key={me.member?.id ?? me.team.id} me={me} members={members} onOpenTeam={() => handleNavigate('team')} />
      )}
      {tab === 'now' && <WorkingNowTab me={me} accessKey={accessKey} />}
      {tab === 'help' && <HelpTab initialDoc={linkedDoc()} />}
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
