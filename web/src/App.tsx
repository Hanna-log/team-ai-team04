import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { api, ApiError } from './api';
import { ConnectScreen } from './components/ConnectScreen';
import { RuleChangeBanner } from './components/RuleChangeBanner';
import { HomeTab } from './components/HomeTab';
import { UndoToast, type Undoable } from './components/UndoToast';
import { CommandPalette, isTypingTarget, type PaletteAction, type PaletteSearch } from './components/CommandPalette';
import { FileHistoryContext } from './components/FileChip';
import { EMPTY_SEARCH, readSearchState, type SearchHit, type SearchState } from './search';
import { useSingleKeyShortcuts } from './shortcuts';
import type { MeResponse, MemberInfo, PendingRuleChange } from './types';
import {
  Activity,
  BookOpen,
  ClipboardList,
  History,
  House,
  KanbanSquare,
  Keyboard,
  KeyRound,
  LifeBuoy,
  LogOut,
  Plus,
  ScrollText,
  Search,
  Settings,
} from 'lucide-react';
import { AppShell, type NavItem } from './components/AppShell';
import { EmptyState, ErrorAlert } from './components/common';
import { Badge } from '@/components/ui/badge';
import { ThemeButton } from './theme';
import { cn } from '@/lib/utils';

// 화면별 코드 나누기(ui/02): 홈(오늘)과 접속 화면만 처음에 받고, 나머지 화면은 열 때 받는다.
const GettingStartedTab = lazy(() => import('./components/GettingStartedTab').then((m) => ({ default: m.GettingStartedTab })));
const ConnectionCheckTab = lazy(() => import('./components/ConnectionCheckTab').then((m) => ({ default: m.ConnectionCheckTab })));
const TeamManagementTab = lazy(() => import('./components/TeamManagementTab').then((m) => ({ default: m.TeamManagementTab })));
const TeamTimelineTab = lazy(() => import('./components/TeamTimelineTab').then((m) => ({ default: m.TeamTimelineTab })));
const PlanBoardTab = lazy(() => import('./components/PlanBoardTab').then((m) => ({ default: m.PlanBoardTab })));
const RulesTab = lazy(() => import('./components/RulesTab').then((m) => ({ default: m.RulesTab })));
const HelpTab = lazy(() => import('./components/HelpTab').then((m) => ({ default: m.HelpTab })));
const WorkingNowTab = lazy(() => import('./components/WorkingNowTab').then((m) => ({ default: m.WorkingNowTab })));
const SearchTab = lazy(() => import('./components/SearchTab').then((m) => ({ default: m.SearchTab })));
const AuditLogTab = lazy(() => import('./components/AuditLogTab').then((m) => ({ default: m.AuditLogTab })));

/**
 * 지금 팀원만(서버가 거름). 응답을 못 받았거나, 지금 팀원이 있는데 빈 목록이 오면(옛 서버) 받은 목록에서 나간 팀원을 뺀다.
 */
async function loadCurrentMembers(teamId: string, all: MemberInfo[]): Promise<MemberInfo[]> {
  const fallback = all.filter((m) => !m.removedAt);
  try {
    const list = await api.listMembers(teamId, '', { current: true });
    if (Array.isArray(list) && (list.length > 0 || fallback.length === 0)) return list;
  } catch {
    // 아래로
  }
  return fallback;
}

/** 예전 버전이 키를 두던 자리. 지금은 읽어서 세션으로 바꾸고 지우기만 한다. */
const LEGACY_STORAGE_KEY = 'teamai_access_key';

type Tab = 'home' | 'start' | 'now' | 'timeline' | 'search' | 'board' | 'rules' | 'check' | 'team' | 'help' | 'audit';

/** 위 가로 메뉴 칸. 지금 작업 중(now)은 오늘에, 시작하기·기록 연결 확인·팀·키 관리는 설정에 묶인다. */
type NavId = 'home' | 'board' | 'timeline' | 'rules' | 'help' | 'settings';

const SETTINGS_TABS: readonly { id: Tab; label: string; icon: typeof KeyRound }[] = [
  { id: 'team', label: '팀·키 관리', icon: KeyRound },
  { id: 'check', label: '기록 연결 확인', icon: Activity },
  { id: 'start', label: '시작하기', icon: BookOpen },
  // 팀 키로 들어왔을 때만 보인다(ops/01).
  { id: 'audit', label: '감사 기록', icon: ClipboardList },
];

/** 팀 기록 안의 탭: 날짜별 기록 목록과 기록 검색(`?tab=search`). */
const TIMELINE_TABS: readonly { id: Tab; label: string; icon: typeof KeyRound }[] = [
  { id: 'timeline', label: '기록 목록', icon: History },
  { id: 'search', label: '검색', icon: Search },
];

function navOf(tab: Tab): NavId {
  if (tab === 'now') return 'home';
  if (tab === 'search') return 'timeline';
  if (tab === 'start' || tab === 'check' || tab === 'team' || tab === 'audit') return 'settings';
  return tab;
}

/** `?tab=` 링크로 바로 열 수 있는 화면(IntelliJ 확장 `now`, 디스코드 알림 `board`·`rules`, 도움말 `help` 포함). */
const LINKABLE_TABS: readonly Tab[] = ['home', 'start', 'now', 'timeline', 'search', 'board', 'rules', 'check', 'team', 'help', 'audit'];
const VALID_TABS: ReadonlySet<string> = new Set<string>(LINKABLE_TABS);

/** 도움말 링크(`?tab=help&doc=<slug>`)가 바로 열 문서 */
function linkedDoc(): string | null {
  return new URLSearchParams(window.location.search).get('doc');
}

function linkedTab(search = window.location.search): Tab | null {
  const raw = new URLSearchParams(search).get('tab');
  if (!raw) return null;
  const normalized = raw === 'settings' ? 'team' : raw;
  return VALID_TABS.has(normalized) ? (normalized as Tab) : null;
}

function tabUrl(nextTab: Tab): string {
  if (!VALID_TABS.has(nextTab) || nextTab === 'home') return '/';
  return `/?tab=${nextTab}`;
}

function readTabFromHistory(state: unknown, search: string): Tab {
  if (state && typeof state === 'object' && 'tab' in state) {
    const raw = (state as { tab?: unknown }).tab;
    if (typeof raw === 'string') {
      const normalized = raw === 'settings' ? 'team' : raw;
      if (VALID_TABS.has(normalized)) return normalized as Tab;
    }
  }
  return linkedTab(search) ?? 'home';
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

const IS_MAC = typeof navigator !== 'undefined' && /Mac|iPhone|iPad/.test(navigator.platform ?? '');

export function App() {
  // 키는 브라우저 어디에도 두지 않는다. 화면의 API 호출은 세션 쿠키로 들어간다(ADR 0013).
  const accessKey = '';
  const [me, setMe] = useState<MeResponse | null>(null);
  const [members, setMembers] = useState<MemberInfo[]>([]);
  // 담당자·@부르기·거르기 후보: 지금 팀원만(나간 팀원은 팀·키 관리의 접힌 목록에만).
  const [currentMembers, setCurrentMembers] = useState<MemberInfo[]>([]);
  // IntelliJ 확장(`?tab=now`)과 디스코드 알림 링크(`?tab=board`·`?tab=rules`)가 화면을 바로 연다.
  const [tab, setTab] = useState<Tab>(() => linkedTab() ?? 'home');
  const tabRef = useRef<Tab>(tab);
  tabRef.current = tab;
  const [focusSessionPk, setFocusSessionPk] = useState<string | null>(null);
  const [focusCardNumber, setFocusCardNumber] = useState<number | null>(null);
  const [createRequest, setCreateRequest] = useState(0);
  const [boardKey, setBoardKey] = useState(0);
  const [paletteOpen, setPaletteOpen] = useState(false);
  const [singleKey, setSingleKey] = useSingleKeyShortcuts();
  const [pendingRules, setPendingRules] = useState<PendingRuleChange[]>([]);
  const [rulePath, setRulePath] = useState<string | null>(null);
  const [booting, setBooting] = useState<boolean>(true);
  const [connectError, setConnectError] = useState<string | null>(null);
  const [loggingOut, setLoggingOut] = useState(false);
  const [logoutError, setLogoutError] = useState<string | null>(null);
  // 검색 화면의 처음 상태(주소 `?tab=search&q=…`, ⌘K 'Enter', 파일 칩). 바뀔 때마다 검색 화면을 새로 연다.
  const [searchSeed, setSearchSeed] = useState<SearchState>(() => readSearchState(window.location.search));
  const [searchKey, setSearchKey] = useState(0);
  // 홈의 '받기'·'알고 진행' 되돌리기 알림. 받기 뒤 계획판으로 옮겨도 남도록 화면 틀에 둔다.
  const [undo, setUndo] = useState<Undoable | null>(null);

  /** 세션 쿠키로 내 정보와 팀원 목록을 읽는다. */
  const enter = useCallback(async () => {
    const profile = await api.getMe('');
    const memberList = await api.listMembers(profile.team.id, '');
    const current = await loadCurrentMembers(profile.team.id, memberList);
    setMe(profile);
    setMembers(memberList);
    setCurrentMembers(current);
    setConnectError(null);
    const fromUrl = linkedTab();
    const initialTab: Tab = fromUrl ?? (profile.kind === 'TEAM' && memberList.length === 0 ? 'team' : 'home');
    tabRef.current = initialTab;
    setTab(initialTab);
    try {
      const nextUrl = fromUrl ? `/${window.location.search}` : tabUrl(initialTab);
      window.history.replaceState({ tab: initialTab }, '', nextUrl);
    } catch {
      // ignore history errors
    }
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
        // 쿠키가 없거나 끝난 세션(401) 또는 백엔드 미연결(5xx)이면 조용히 첫 화면을 보인다.
        if (legacyError) setConnectError(legacyError);
        else if (err instanceof ApiError && err.status !== 401 && err.status < 500) setConnectError(err.message);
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
    setCurrentMembers(await loadCurrentMembers(me.team.id, list));
  }, [me, accessKey]);

  async function handleDisconnect() {
    setLoggingOut(true);
    setLogoutError(null);
    try {
      await api.logout();
      setMe(null);
      setMembers([]);
      setCurrentMembers([]);
      setConnectError(null);
      tabRef.current = 'home';
      setTab('home');
      try {
        window.history.replaceState({ view: 'landing' }, '', '/');
      } catch {
        // ignore history errors
      }
    } catch {
      setLogoutError('로그아웃에 실패했습니다. 다시 시도해 주세요.');
    } finally {
      setLoggingOut(false);
    }
  }

  useEffect(() => {
    function onPopState(e: PopStateEvent) {
      // 비로그인 상태에서는 절대 로그인 화면이나 이전 팀 탭을 복원하지 않는다.
      if (!me) return;
      const nextTab = readTabFromHistory(e.state, window.location.search);
      if (nextTab !== 'timeline') setFocusSessionPk(null);
      if (nextTab === 'rules') setRulePath(null);
      setFocusCardNumber(null);
      setCreateRequest(0);
      if (nextTab === 'search') {
        setSearchSeed(readSearchState(window.location.search));
        setSearchKey((k) => k + 1);
      }
      tabRef.current = nextTab;
      setTab(nextTab);
    }
    window.addEventListener('popstate', onPopState);
    return () => window.removeEventListener('popstate', onPopState);
  }, [me]);

  const handleNavigate = useCallback((nextTab: Tab) => {
    const safeTab: Tab = VALID_TABS.has(nextTab) ? nextTab : 'home';
    if (safeTab !== 'timeline') setFocusSessionPk(null);
    if (safeTab === 'rules') setRulePath(null);
    setFocusCardNumber(null);
    setCreateRequest(0);
    if (tabRef.current !== safeTab) {
      tabRef.current = safeTab;
      try {
        window.history.pushState({ tab: safeTab }, '', tabUrl(safeTab));
      } catch {
        // ignore history errors
      }
    }
    setTab(safeTab);
  }, []);

  function handleNav(id: NavId) {
    handleNavigate(id === 'settings' ? 'team' : id);
  }

  function openRule(path: string) {
    handleNavigate('rules');
    setRulePath(path);
  }

  const openSessionFromBoard = useCallback(
    (sessionPk: string) => {
      handleNavigate('timeline');
      setFocusSessionPk(sessionPk);
    },
    [handleNavigate],
  );

  const openCard = useCallback(
    (cardNumber: number) => {
      handleNavigate('board');
      setFocusCardNumber(cardNumber);
      setBoardKey((k) => k + 1);
    },
    [handleNavigate],
  );

  const openSearch = useCallback(
    (state: SearchState) => {
      handleNavigate('search');
      setSearchSeed(state);
      setSearchKey((k) => k + 1);
    },
    [handleNavigate],
  );

  /** 파일 칩: "이 파일의 기록"(그 파일로 거른 검색 화면). */
  const openFileHistory = useCallback((path: string) => openSearch({ ...EMPTY_SEARCH, file: path }), [openSearch]);

  const openHit = useCallback(
    (hit: SearchHit) => {
      if (hit.target.sessionPk) openSessionFromBoard(hit.target.sessionPk);
      else if (hit.target.cardNumber != null) openCard(hit.target.cardNumber);
    },
    [openSessionFromBoard, openCard],
  );

  const paletteSearch: PaletteSearch | undefined = useMemo(() => {
    if (!me) return undefined;
    return {
      preview: async (query, signal) => {
        const params = new URLSearchParams({ q: query, limit: '6' });
        const res = await api.searchRecords(me.team.id, params, accessKey, signal);
        return Array.isArray(res?.items) ? res.items : [];
      },
      openAll: (query) => openSearch({ ...EMPTY_SEARCH, q: query }),
      openHit,
    };
  }, [me, accessKey, openSearch, openHit]);

  const newCard = useCallback(() => {
    handleNavigate('board');
    setCreateRequest((n) => n + 1);
  }, [handleNavigate]);

  // ⌘K(맥)·Ctrl+K로 빠른 이동 창, 입력 칸 밖에서 `C`로 새 카드(한 글자 단축키를 켰을 때만).
  useEffect(() => {
    if (!me) return;
    function onKey(e: KeyboardEvent) {
      if ((e.metaKey || e.ctrlKey) && !e.altKey && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setPaletteOpen((v) => !v);
        return;
      }
      if (!singleKey || paletteOpen || e.metaKey || e.ctrlKey || e.altKey || e.repeat) return;
      if ((e.key === 'c' || e.key === 'C') && !isTypingTarget(e.target)) {
        e.preventDefault();
        newCard();
      }
    }
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [me, paletteOpen, newCard, singleKey]);

  const pendingCount = pendingRules.filter((p) => (p.status ?? 'PENDING') === 'PENDING').length;

  const navItems: readonly NavItem<NavId>[] = useMemo(
    () => [
      { id: 'home', label: '오늘', icon: House },
      { id: 'board', label: '계획판', icon: KanbanSquare },
      { id: 'timeline', label: '팀 기록', icon: History },
      { id: 'rules', label: '공용 규칙', icon: ScrollText, count: pendingCount, countLabel: '승인 대기' },
      { id: 'help', label: '자료실', icon: LifeBuoy },
      { id: 'settings', label: '설정', icon: Settings },
    ],
    [pendingCount],
  );

  const paletteActions: PaletteAction[] = useMemo(
    () => [
      ...navItems.map((n) => ({
        id: `go-${n.id}`,
        label: n.label,
        group: '화면 이동',
        icon: n.icon,
        run: () => handleNav(n.id),
      })),
      { id: 'go-search', label: '기록 검색', group: '화면 이동', icon: Search, run: () => openSearch(EMPTY_SEARCH) },
      { id: 'new-card', label: '새 카드', group: '만들기', icon: Plus, hint: singleKey ? 'C' : undefined, run: newCard },
      {
        id: 'single-key',
        label: singleKey ? '한 글자 단축키(C) 끄기' : '한 글자 단축키(C) 켜기',
        group: '설정',
        icon: Keyboard,
        run: () => setSingleKey(!singleKey),
      },
    ],
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [navItems, newCard, singleKey, openSearch],
  );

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

  const shortcut = IS_MAC ? '⌘K' : 'Ctrl K';

  return (
    <AppShell
      navItems={navItems}
      current={navOf(tab)}
      onNavigate={handleNav}
      brand={
        <>
          <span aria-hidden="true" className="grid size-5.5 place-items-center rounded-md bg-primary text-xs font-bold text-primary-foreground">
            T
          </span>
          <strong className="truncate text-base font-semibold">{me.team.name}</strong>
          <Badge variant={me.kind === 'TEAM' ? 'default' : 'secondary'}>
            {me.kind === 'TEAM' ? '팀 키' : `팀원 · ${me.member?.name ?? ''}`}
          </Badge>
        </>
      }
      actions={
        <>
          <button
            type="button"
            onClick={() => setPaletteOpen(true)}
            // 접근 이름은 보이는 글자를 그대로 담는다(WCAG 2.5.3). 좁은 화면에서는 글자가 숨어도 이름은 같다.
            aria-label={`기록 검색·화면 이동 ${shortcut}`}
            className="inline-flex h-8 items-center gap-2 rounded-md border border-border bg-background px-2.5 text-sm text-muted-foreground hover:text-foreground sm:min-w-48"
          >
            <Search aria-hidden="true" className="size-3.5" />
            <span aria-hidden="true" className="hidden sm:inline">기록 검색·화면 이동</span>
            <kbd className="ml-auto rounded-sm border border-border bg-card px-1.5 font-mono text-xs">{shortcut}</kbd>
          </button>
          <ThemeButton />
          <button
            type="button"
            onClick={newCard}
            className="inline-flex h-8 items-center gap-1.5 rounded-md bg-primary px-2.5 text-sm font-semibold text-primary-foreground hover:opacity-90"
          >
            <Plus aria-hidden="true" className="size-3.5" />
            새 카드 {singleKey && <kbd className="font-mono text-xs opacity-60">C</kbd>}
          </button>
          <button
            type="button"
            disabled={loggingOut}
            onClick={handleDisconnect}
            aria-label="키 변경(로그아웃)"
            className="inline-flex h-8 items-center gap-1.5 rounded-md px-2 text-sm text-foreground-2 hover:bg-accent hover:text-foreground disabled:opacity-50"
          >
            <LogOut aria-hidden="true" className="size-3.5" />
            <span className="hidden sm:inline">키 변경(로그아웃)</span>
          </button>
        </>
      }
    >
      <FileHistoryContext.Provider value={openFileHistory}>
      <CommandPalette open={paletteOpen} onClose={() => setPaletteOpen(false)} actions={paletteActions} search={paletteSearch} />
      {logoutError && <ErrorAlert>{logoutError}</ErrorAlert>}
      {(tab === 'timeline' || tab === 'board') && (
        <RuleChangeBanner
          pending={pendingRules}
          onOpen={openRule}
          onCheck={me.kind === 'MEMBER' ? async (versionId) => {
            await api.checkRuleFindings(me.team.id, versionId, accessKey);
            setPendingRules((list) => list.filter((p) => p.versionId !== versionId));
          } : undefined}
        />
      )}
      {navOf(tab) === 'timeline' && (
        <nav aria-label="팀 기록 메뉴" className="flex flex-wrap gap-1 border-b border-border pb-2">
          {TIMELINE_TABS.map((s) => {
            const Icon = s.icon;
            return (
              <button
                key={s.id}
                type="button"
                aria-current={tab === s.id ? 'page' : undefined}
                onClick={() => (s.id === 'search' ? openSearch(EMPTY_SEARCH) : handleNavigate(s.id))}
                className={cn(
                  'inline-flex h-8 items-center gap-1.5 rounded-md px-2.5 text-base text-foreground-2 hover:bg-accent hover:text-foreground',
                  tab === s.id && 'bg-muted font-semibold text-foreground',
                )}
              >
                <Icon aria-hidden="true" className="size-3.5" />
                {s.label}
              </button>
            );
          })}
        </nav>
      )}
      {navOf(tab) === 'settings' && (
        <div className="flex flex-wrap items-center gap-1 border-b border-border pb-2">
        {/* 본문 바로가기로 들어온 화면 읽기 프로그램이 화면 이름부터 듣도록(설정 아래 카드들은 h2) */}
        <h1 className="sr-only">설정</h1>
        <nav aria-label="설정 메뉴" className="flex flex-wrap gap-1">
          {SETTINGS_TABS.filter((s) => s.id !== 'audit' || me.kind === 'TEAM').map((s) => {
            const Icon = s.icon;
            return (
              <button
                key={s.id}
                type="button"
                aria-current={tab === s.id ? 'page' : undefined}
                onClick={() => handleNavigate(s.id)}
                className={cn(
                  'inline-flex h-8 items-center gap-1.5 rounded-md px-2.5 text-base text-foreground-2 hover:bg-accent hover:text-foreground',
                  tab === s.id && 'bg-muted font-semibold text-foreground',
                )}
              >
                <Icon aria-hidden="true" className="size-3.5" />
                {s.label}
              </button>
            );
          })}
        </nav>
          <label className="ml-auto inline-flex h-8 cursor-pointer items-center gap-2 px-1 text-sm text-foreground-2">
            <input
              type="checkbox"
              checked={singleKey}
              onChange={(e) => setSingleKey(e.target.checked)}
              className="size-4 accent-emphasis"
            />
            한 글자 단축키 켜기(C로 새 카드)
          </label>
        </div>
      )}
      {tab === 'home' && (
        <HomeTab
          me={me}
          accessKey={accessKey}
          members={members}
          onOpenCard={openCard}
          onOpenRule={openRule}
          onOpenTimeline={() => handleNavigate('timeline')}
          onOpenBoard={() => handleNavigate('board')}
          onOpenWorkingNow={() => handleNavigate('now')}
          onUndoable={setUndo}
        />
      )}
      <Suspense fallback={<EmptyState>화면을 불러오는 중…</EmptyState>}>
      {tab === 'rules' && <RulesTab
          key={rulePath ?? ''}
          me={me}
          accessKey={accessKey}
          initialPath={rulePath}
          onPendingChange={setPendingRules}
        />}
      {tab === 'timeline' && (
        <TeamTimelineTab
          me={me}
          accessKey={accessKey}
          members={members}
          currentMembers={currentMembers}
          initialSessionPk={focusSessionPk}
        />
      )}
      {tab === 'search' && (
        <SearchTab
          key={searchKey}
          me={me}
          accessKey={accessKey}
          members={members}
          initial={searchSeed}
          onOpenSession={openSessionFromBoard}
          onOpenCard={openCard}
        />
      )}
      {tab === 'board' && (
        <PlanBoardTab
          key={boardKey}
          me={me}
          accessKey={accessKey}
          members={members}
          currentMembers={currentMembers}
          onOpenSession={openSessionFromBoard}
          focusCardNumber={focusCardNumber}
          createRequest={createRequest}
        />
      )}
      {tab === 'start' && (
        <GettingStartedTab
          key={me.member?.id ?? me.team.id}
          me={me}
          members={currentMembers}
          onOpenTeam={() => handleNavigate('team')}
          onOpenCheck={() => handleNavigate('check')}
        />
      )}
      {tab === 'now' && <WorkingNowTab me={me} accessKey={accessKey} members={currentMembers} />}
      {tab === 'help' && <HelpTab initialDoc={linkedDoc()} />}
      {tab === 'check' && (
        <ConnectionCheckTab
          me={me}
          accessKey={accessKey}
          members={currentMembers}
          onOpenTeam={() => handleNavigate('team')}
        />
      )}
      {tab === 'audit' && <AuditLogTab me={me} accessKey={accessKey} />}
      {tab === 'team' && (
        <TeamManagementTab
          me={me}
          accessKey={accessKey}
          members={members}
          onMembersChanged={refreshMembers}
          onSwitchKey={loadSession}
        />
      )}
      </Suspense>
      </FileHistoryContext.Provider>
      <UndoToast item={undo} onClose={() => setUndo(null)} />
    </AppShell>
  );
}

export default App;
