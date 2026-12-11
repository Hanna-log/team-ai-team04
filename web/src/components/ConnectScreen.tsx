import { useEffect, useState, type FormEvent } from 'react';
import { ArrowLeft, ArrowUpRight, Check, Copy, Download, Layers, Search, ShieldAlert, Terminal } from 'lucide-react';
import { api, ApiError } from '../api';
import type { TeamCreated } from '../types';
import { ErrorAlert, SecretBox, SuccessAlert } from './common';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { ThemeButton } from '@/theme';
import { cn } from '@/lib/utils';

const GITHUB_URL = 'https://github.com/kim-yejunn/team-ai';
// 이 서버는 원작 team-ai를 고급 프로젝트 4팀이 팀 상황에 맞게 일부 고쳐 쓰는 포크다. 원작자와 원본 저장소를 첫 화면에 밝힌다.
const FORK_URL = 'https://github.com/Hanna-log/team-ai-team04';

interface ConnectScreenProps {
  onConnect: (key: string) => Promise<void>;
  externalError?: string | null;
}

type SearchDemoKey = 'overlap' | 'file';
type ConnectView = 'landing' | 'start';

const CONNECT_VIEWS: ReadonlySet<string> = new Set<ConnectView>(['landing', 'start']);

function readConnectView(state: unknown, search: string): ConnectView {
  if (state && typeof state === 'object' && 'view' in state) {
    const raw = (state as { view?: unknown }).view;
    if (typeof raw === 'string' && CONNECT_VIEWS.has(raw)) {
      return raw as ConnectView;
    }
  }
  const params = new URLSearchParams(search);
  const viewParam = params.get('view');
  if (viewParam && CONNECT_VIEWS.has(viewParam)) {
    return viewParam as ConnectView;
  }
  if (params.get('start') === '1') {
    return 'start';
  }
  return 'landing';
}

export function ConnectScreen({ onConnect, externalError }: ConnectScreenProps) {
  const [view, setView] = useState<ConnectView>(() =>
    externalError ? 'start' : readConnectView(window.history.state, window.location.search),
  );
  const [mode, setMode] = useState<'connect' | 'create'>('connect');
  const [keyInput, setKeyInput] = useState('');
  const [teamName, setTeamName] = useState('');
  const [createdTeam, setCreatedTeam] = useState<TeamCreated | null>(null);
  const [copied, setCopied] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  /** 삭제 예정 팀의 팀 키로 들어오려 했을 때 되살리기 단추를 보인다. */
  const [restorable, setRestorable] = useState(false);
  const [restored, setRestored] = useState<string | null>(null);
  const [searchDemo, setSearchDemo] = useState<SearchDemoKey>('overlap');

  useEffect(() => {
    if (externalError) {
      setView('start');
    }
  }, [externalError]);

  useEffect(() => {
    function onPopState(e: PopStateEvent) {
      setView(readConnectView(e.state, window.location.search));
    }
    window.addEventListener('popstate', onPopState);
    return () => window.removeEventListener('popstate', onPopState);
  }, []);

  function navigateView(nextView: ConnectView) {
    const safeView: ConnectView = CONNECT_VIEWS.has(nextView) ? nextView : 'landing';
    if (view !== safeView) {
      try {
        window.history.pushState({ view: safeView }, '', safeView === 'start' ? '/?view=start' : '/');
      } catch {
        // ignore history errors
      }
      setView(safeView);
    }
  }

  function openStart(nextMode?: 'connect' | 'create') {
    if (nextMode) setMode(nextMode);
    navigateView('start');
    try {
      window.scrollTo?.({ top: 0, behavior: 'smooth' });
    } catch {
      // jsdom 환경에서는 scrollTo가 미구현일 수 있다.
    }
  }

  function scrollToSection(id: string) {
    navigateView('landing');
    requestAnimationFrame(() => {
      document.getElementById(id)?.scrollIntoView?.({ behavior: 'smooth' });
    });
  }

  async function handleConnectSubmit(e: FormEvent) {
    e.preventDefault();
    const trimmed = keyInput.trim();
    if (!trimmed) {
      setError('팀 키 또는 개인 키를 입력해 주세요.');
      return;
    }
    setError(null);
    setRestorable(false);
    setRestored(null);
    setLoading(true);
    try {
      await onConnect(trimmed);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '키 확인 중 오류가 발생했습니다.');
      setRestorable(err instanceof ApiError && err.code === 'TEAM_DELETION_SCHEDULED');
    } finally {
      setLoading(false);
    }
  }

  async function handleRestore() {
    const trimmed = keyInput.trim();
    setError(null);
    setLoading(true);
    try {
      const team = await api.restoreTeam(trimmed);
      setRestorable(false);
      setRestored(team.name);
      await onConnect(trimmed);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '팀을 되살리지 못했습니다.');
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

  function downloadTeamKeyFile(team: TeamCreated) {
    const safeName = team.name.replace(/[^\p{L}\p{N}_-]+/gu, '-').replace(/^-+|-+$/g, '') || 'team';
    const payload = JSON.stringify(
      {
        teamId: team.id,
        teamName: team.name,
        teamKey: team.teamKey,
        createdAt: team.createdAt,
      },
      null,
      2,
    );
    const blob = new Blob([`${payload}\n`], { type: 'application/json;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `teamai-team-key-${safeName}.json`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  }

  const displayError = error || externalError;

  const tabClass = (active: boolean) =>
    cn(
      'h-8 flex-1 rounded-sm px-3 text-base font-medium text-muted-foreground transition-colors focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none',
      active && 'bg-card text-foreground shadow-sm',
    );

  return (
    <div className="min-h-screen overflow-x-hidden bg-background text-foreground">
      {/* 상단 네비게이션 바 */}
      <header className="sticky top-0 z-20 border-b border-border bg-background/95 backdrop-blur-sm">
        <div className="mx-auto flex h-14 max-w-[1020px] items-center justify-between gap-3 px-4 sm:px-8">
          <button
            type="button"
            onClick={() => navigateView('landing')}
            className="inline-flex shrink-0 items-center gap-2 text-lg font-bold tracking-tight whitespace-nowrap text-foreground"
          >
            <svg width="21" height="21" viewBox="0 0 24 24" fill="none" aria-hidden="true">
              <circle cx="6" cy="6" r="3" className="stroke-emphasis" strokeWidth="2.2" />
              <circle cx="18" cy="6" r="3" className="stroke-live" strokeWidth="2.2" />
              <circle cx="6" cy="18" r="3" className="stroke-emphasis" strokeWidth="2.2" />
              <circle cx="18" cy="18" r="3" className="stroke-live" strokeWidth="2.2" />
              <path d="M8.5 8.5L15.5 15.5M15.5 8.5L8.5 15.5" className="stroke-emphasis" strokeWidth="2" strokeLinecap="round" />
            </svg>
            <span>team-ai</span>
          </button>

          <nav aria-label="상단 메뉴" className="flex items-center gap-2 sm:gap-4">
            <button
              type="button"
              onClick={() => scrollToSection('feat-sec')}
              className="hidden text-base font-medium whitespace-nowrap text-foreground-2 transition-colors hover:text-foreground sm:inline-block"
            >
              기능
            </button>
            <button
              type="button"
              onClick={() => scrollToSection('trust-sec')}
              className="hidden text-base font-medium whitespace-nowrap text-foreground-2 transition-colors hover:text-foreground sm:inline-block"
            >
              보안
            </button>
            <a
              href={GITHUB_URL}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-0.5 text-base font-medium whitespace-nowrap text-foreground-2 transition-colors hover:text-foreground"
            >
              <span>GitHub</span>
              <ArrowUpRight aria-hidden="true" className="size-3.5" />
            </a>
            <ThemeButton />
            {view === 'landing' ? (
              <Button
                type="button"
                size="sm"
                onClick={() => openStart('connect')}
                className="shrink-0 whitespace-nowrap bg-emphasis text-primary-foreground hover:opacity-90"
              >
                시작하기
              </Button>
            ) : (
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() => navigateView('landing')}
                className="shrink-0 whitespace-nowrap"
              >
                <ArrowLeft aria-hidden="true" className="size-3.5" />
                <span>소개 화면</span>
              </Button>
            )}
          </nav>
        </div>
      </header>

      {view === 'landing' ? (
        <main>
          {/* 히어로 섹션 */}
          <section className="mx-auto max-w-[1020px] px-4 pt-10 pb-8 sm:px-8 sm:pt-14 sm:pb-10">
            <div className="grid grid-cols-1 items-end gap-8 md:grid-cols-[minmax(0,7fr)_minmax(0,5fr)] md:gap-10">
              <div className="min-w-0">
                <h1 className="text-[1.85rem] leading-[1.18] font-bold tracking-tight text-foreground sm:text-[2.45rem]">
                  같은 저장소를 고치는 팀의
                  <br />
                  AI 세션과 직접 작업을 잇습니다
                </h1>
                <p className="mt-3.5 max-w-[50ch] text-[15px] leading-[1.65] text-foreground-2">
                  커밋하기 전에도 누가 어느 파일을 수정 중인지 바로 보고, 이전 AI 세션의 결정과 PR 리뷰를 다음 세션으로 자동 전달합니다.
                </p>
                <div className="mt-5 flex flex-wrap gap-2.5">
                  <Button
                    type="button"
                    size="lg"
                    onClick={() => openStart('connect')}
                    className="h-10 bg-emphasis px-5 text-base font-semibold text-primary-foreground hover:opacity-90"
                  >
                    시작하기
                  </Button>
                  <a
                    href={GITHUB_URL}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="inline-flex h-10 items-center gap-1.5 rounded-md border border-input bg-card px-4 text-base font-medium text-foreground transition-colors hover:bg-accent"
                  >
                    <span>GitHub 저장소</span>
                    <ArrowUpRight aria-hidden="true" className="size-4 text-muted-foreground" />
                  </a>
                </div>
                <p className="mt-4 max-w-[60ch] text-sm leading-relaxed text-muted-foreground">
                  원작 <a className="underline underline-offset-2 hover:text-foreground" href={GITHUB_URL} target="_blank" rel="noopener noreferrer">team-ai</a>
                  {' '}· 만든 사람 김예준·김어진. 이 서버는 스프린트 고급 프로젝트 4팀이 원작을 바탕으로 팀 상황에 맞게 일부 고쳐 쓰는{' '}
                  <a className="underline underline-offset-2 hover:text-foreground" href={FORK_URL} target="_blank" rel="noopener noreferrer">포크</a>예요.
                </p>
              </div>

              <dl className="border-t border-border">
                <div className="flex items-baseline justify-between gap-3 border-b border-border py-2.5 text-base">
                  <dt className="shrink-0 font-semibold whitespace-nowrap text-foreground">코딩 에이전트</dt>
                  <dd className="text-right text-foreground-2">Claude Code, Codex, Antigravity</dd>
                </div>
                <div className="flex items-baseline justify-between gap-3 border-b border-border py-2.5 text-base">
                  <dt className="shrink-0 font-semibold whitespace-nowrap text-foreground">AI 미사용 팀원</dt>
                  <dd className="text-right text-foreground-2">IntelliJ 확장, Git 훅</dd>
                </div>
                <div className="flex items-baseline justify-between gap-3 border-b border-border py-2.5 text-base">
                  <dt className="shrink-0 font-semibold whitespace-nowrap text-foreground">프라이버시</dt>
                  <dd className="text-right text-foreground-2">원문 기본 비전송, 이중 마스킹</dd>
                </div>
                <div className="flex items-baseline justify-between gap-3 border-b border-border py-2.5 text-base">
                  <dt className="shrink-0 font-semibold whitespace-nowrap text-foreground">운영 방식</dt>
                  <dd className="text-right text-foreground-2">셀프 호스팅 (Docker Compose)</dd>
                </div>
              </dl>
            </div>
          </section>

          {/* 스테이지 1: 메인 대시보드 라이브 UI 프리뷰 */}
          <section aria-label="오늘 대시보드 미리보기" className="mx-auto max-w-[1020px] px-4 pb-12 sm:px-8 sm:pb-14">
            <div className="overflow-hidden rounded-xl border border-border bg-card shadow-sm">
              <div className="flex items-center justify-between gap-2 border-b border-border bg-muted px-3.5 py-2 text-sm text-muted-foreground">
                <div className="flex items-center gap-1.5" aria-hidden="true">
                  <span className="block size-2.5 rounded-full bg-input" />
                  <span className="block size-2.5 rounded-full bg-input" />
                  <span className="block size-2.5 rounded-full bg-input" />
                </div>
                <span className="min-w-0 truncate font-mono text-sm">team-ai.duckdns.org / 오늘</span>
                <span className="shrink-0 rounded-sm border border-border bg-background px-2 py-0.5 font-mono text-xs whitespace-nowrap text-foreground-2">
                  ⌘K 검색
                </span>
              </div>

              <div className="grid min-h-[340px] grid-cols-1 md:grid-cols-[172px_minmax(0,1fr)]">
                <aside className="hidden flex-col gap-1 border-r border-border bg-muted/60 p-3 md:flex" aria-hidden="true">
                  <div className="mb-1.5 border-b border-border px-2 pb-2.5 text-sm font-bold text-foreground">
                    스터디룸 예약
                  </div>
                  <div className="flex items-center justify-between rounded-md border border-border bg-card px-2 py-1.5 text-sm font-semibold text-foreground">
                    <span>오늘</span>
                    <span className="rounded-full bg-signal-overlap-bg px-1.5 py-0.5 text-xs font-bold text-signal-overlap tabular">
                      3
                    </span>
                  </div>
                  <div className="rounded-md px-2 py-1.5 text-sm text-foreground-2">지금 작업 중</div>
                  <div className="rounded-md px-2 py-1.5 text-sm text-foreground-2">팀 기록</div>
                  <div className="rounded-md px-2 py-1.5 text-sm text-foreground-2">계획판</div>
                  <div className="rounded-md px-2 py-1.5 text-sm text-foreground-2">공용 규칙</div>
                  <div className="rounded-md px-2 py-1.5 text-sm text-foreground-2">설정</div>
                </aside>

                <div className="flex min-w-0 flex-col gap-3.5 bg-background p-4 sm:p-5">
                  <div className="flex flex-wrap items-baseline justify-between gap-2">
                    <span className="text-lg font-bold tracking-tight text-foreground">확인할 것 3개</span>
                    <span className="text-sm whitespace-nowrap text-muted-foreground">김예준 · Claude Code</span>
                  </div>

                  {/* 파일 겹침 배너 */}
                  <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-signal-overlap-border bg-signal-overlap-bg px-3.5 py-2.5 text-sm">
                    <div className="flex min-w-0 flex-wrap items-center gap-2">
                      <span className="inline-flex shrink-0 items-center gap-1 font-bold whitespace-nowrap text-signal-overlap">
                        <Layers aria-hidden="true" className="size-3.5" />
                        파일 겹침
                      </span>
                      <code className="min-w-0 truncate font-mono font-semibold text-foreground">
                        ReservationService.java
                      </code>
                      <span className="text-foreground-2">김예준(Claude Code) ↔ 최하린(IntelliJ · AI 안 씀)</span>
                    </div>
                    <span className="shrink-0 rounded-md border border-signal-overlap-border bg-card px-2.5 py-1 text-xs font-semibold whitespace-nowrap text-foreground">
                      팀원에게 알리기
                    </span>
                  </div>

                  {/* 2열 대시보드 */}
                  <div className="grid grid-cols-1 gap-3.5 md:grid-cols-[minmax(0,1.15fr)_minmax(0,0.85fr)]">
                    <div className="min-w-0 rounded-lg border border-border bg-card px-3.5 py-3">
                      <div className="mb-2.5 flex items-center justify-between text-sm font-bold text-foreground-2">
                        <span>나에게 온 것</span>
                        <span className="tabular">2건</span>
                      </div>
                      <div className="flex items-center justify-between gap-2 border-b border-border py-2 text-sm">
                        <div className="min-w-0 flex-1 text-foreground">
                          <strong className="mr-1.5 whitespace-nowrap shrink-0">박서연</strong>
                          <span className="text-foreground-2">@김예준 취소 제한 30분 맞나요?</span>
                        </div>
                        <span className="shrink-0 rounded-sm border border-border bg-muted px-2 py-0.5 text-xs font-semibold whitespace-nowrap text-foreground-2">
                          답장
                        </span>
                      </div>
                      <div className="flex items-center justify-between gap-2 pt-2 text-sm">
                        <div className="min-w-0 flex-1 text-foreground">
                          <strong className="mr-1.5 whitespace-nowrap shrink-0">이도윤</strong>
                          <span className="text-foreground-2">알림 재시도 테스트 인수인계</span>
                        </div>
                        <span className="shrink-0 rounded-sm border border-signal-check-passed-border bg-signal-check-passed-bg px-2 py-0.5 text-xs font-semibold whitespace-nowrap text-signal-check-passed">
                          받기
                        </span>
                      </div>
                    </div>

                    <div className="min-w-0 rounded-lg border border-border bg-card px-3.5 py-3">
                      <div className="mb-2.5 flex items-center justify-between text-sm font-bold text-foreground-2">
                        <span>지금 작업 중</span>
                        <span className="tabular">3명</span>
                      </div>
                      <div className="flex items-center justify-between gap-2 border-b border-border py-1.5 text-sm">
                        <span className="flex shrink-0 items-center gap-1.5 whitespace-nowrap text-foreground">
                          <span className="size-2 rounded-full bg-signal-overlap" aria-hidden="true" />
                          <strong>최하린</strong>
                          <span className="text-foreground-2">· AI 안 씀</span>
                        </span>
                        <code className="min-w-0 truncate font-mono text-muted-foreground">ReservationService</code>
                      </div>
                      <div className="flex items-center justify-between gap-2 border-b border-border py-1.5 text-sm">
                        <span className="flex shrink-0 items-center gap-1.5 whitespace-nowrap text-foreground">
                          <span className="size-2 rounded-full bg-live" aria-hidden="true" />
                          <strong>박서연</strong>
                          <span className="text-foreground-2">· Codex</span>
                        </span>
                        <code className="min-w-0 truncate font-mono text-muted-foreground">SearchController</code>
                      </div>
                      <div className="flex items-center justify-between gap-2 pt-1.5 text-sm">
                        <span className="flex shrink-0 items-center gap-1.5 whitespace-nowrap text-foreground">
                          <span className="size-2 rounded-full bg-live" aria-hidden="true" />
                          <strong>이도윤</strong>
                          <span className="text-foreground-2">· Antigravity</span>
                        </span>
                        <code className="min-w-0 truncate font-mono text-muted-foreground">PaymentWebhook</code>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </section>

          {/* 기능 1: IntelliJ 에디터 상단 겹침 경고 띠 */}
          <section id="feat-sec" className="border-t border-border bg-muted/50 py-12 sm:py-14">
            <div className="mx-auto grid max-w-[1020px] grid-cols-1 items-center gap-7 px-4 sm:px-8 md:grid-cols-[minmax(0,5fr)_minmax(0,7fr)] md:gap-10">
              <div className="min-w-0">
                <h2 className="text-[1.35rem] leading-[1.26] font-bold tracking-tight text-foreground sm:text-[1.7rem]">
                  커밋 전에 겹침을 먼저 막습니다
                </h2>
                <p className="mt-3 text-[14.5px] leading-[1.65] text-foreground-2">
                  AI 에이전트가 수정 중인 파일을 다른 팀원이 IntelliJ에서 열면 에디터 상단에 바로 경고 띠가 뜹니다.
                </p>
                <ul className="mt-4 divide-y divide-border border-t border-b border-border text-[13.5px] text-foreground">
                  <li className="py-2">편집 중인 파일 경로만 전송하며 소스 코드는 보내지 않습니다</li>
                  <li className="py-2">AI를 쓰지 않는 팀원도 IntelliJ 확장 하나로 동일하게 협업합니다</li>
                </ul>
              </div>

              <div className="flex min-h-[316px] min-w-0 flex-col overflow-hidden rounded-xl border border-border bg-card shadow-sm md:h-[316px]">
                <div className="flex items-center overflow-x-auto border-b border-border bg-muted text-sm">
                  <div className="shrink-0 border-r border-border bg-card px-3.5 py-2 font-mono font-semibold whitespace-nowrap text-foreground shadow-[inset_0_-2px_0_var(--emphasis)]">
                    ReservationService.java
                  </div>
                  <div className="shrink-0 border-r border-border px-3.5 py-2 font-mono whitespace-nowrap text-muted-foreground">
                    ReservationRepository.java
                  </div>
                </div>
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-signal-overlap-border bg-signal-overlap-bg px-3.5 py-2.5 text-sm">
                  <span className="min-w-0 text-foreground">
                    <strong className="mr-1 whitespace-nowrap text-signal-overlap">겹침 경고</strong>
                    <span className="text-foreground-2">· 김예준(Claude Code)이 #2 예약 API 카드에서 수정 중</span>
                  </span>
                  <span className="shrink-0 rounded-md border border-signal-overlap-border bg-card px-2.5 py-1 text-xs font-semibold whitespace-nowrap text-foreground">
                    알고 진행
                  </span>
                </div>
                <div className="flex-1 overflow-hidden bg-background px-4 py-3.5 font-mono text-sm leading-[1.75] text-muted-foreground">
                  <div className="flex gap-3.5">
                    <span className="w-5 shrink-0 text-right select-none">41</span>
                    <span className="truncate">@Transactional</span>
                  </div>
                  <div className="flex gap-3.5">
                    <span className="w-5 shrink-0 text-right select-none">42</span>
                    <span className="truncate">public Reservation reserve(Long roomId, TimeSlot slot) {'{'}</span>
                  </div>
                  <div className="-mx-4 flex gap-3.5 bg-signal-overlap-bg px-4 text-foreground">
                    <span className="w-5 shrink-0 text-right text-muted-foreground select-none">43</span>
                    <span className="truncate">validateNoOverlap(roomId, slot); // DB 유니크 제약 + 동시 수정 감지</span>
                  </div>
                  <div className="flex gap-3.5">
                    <span className="w-5 shrink-0 text-right select-none">44</span>
                    <span className="truncate">return repository.save(Reservation.of(roomId, slot));</span>
                  </div>
                  <div className="flex gap-3.5">
                    <span className="w-5 shrink-0 text-right select-none">45</span>
                    <span>{'}'}</span>
                  </div>
                </div>
                <div className="flex items-center justify-between gap-2 border-t border-border bg-muted px-3.5 py-1.5 font-mono text-xs text-muted-foreground">
                  <span className="truncate">team-ai: 연결됨 (코드 미전송)</span>
                  <span className="shrink-0 whitespace-nowrap">겹침 1 · UTF-8</span>
                </div>
              </div>
            </div>
          </section>

          {/* 기능 2: 다음 AI 세션 자동 맥락 주입 */}
          <section className="border-t border-border bg-background py-12 sm:py-14">
            <div className="mx-auto grid max-w-[1020px] grid-cols-1 items-center gap-7 px-4 sm:px-8 md:grid-cols-[minmax(0,7fr)_minmax(0,5fr)] md:gap-10">
              <div className="order-2 flex min-h-[316px] min-w-0 flex-col overflow-hidden rounded-xl border border-border bg-card shadow-sm md:order-1 md:h-[316px]">
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border bg-muted px-3.5 py-2 text-sm">
                  <div className="flex min-w-0 items-center gap-2 font-mono font-semibold text-foreground">
                    <Terminal aria-hidden="true" className="size-3.5 shrink-0 text-emphasis" />
                    <span className="truncate">SessionStart 훅 · Claude Code</span>
                  </div>
                  <span className="shrink-0 rounded-full border border-signal-context-border bg-signal-context-bg px-2 py-0.5 text-xs font-semibold whitespace-nowrap text-signal-context">
                    맥락 3건 자동 주입
                  </span>
                </div>

                <div className="flex flex-1 flex-col gap-2.5 overflow-hidden bg-background p-3.5">
                  <div className="truncate font-mono text-xs text-muted-foreground">
                    $ claude # .teamai/hooks/session-start.sh → #2 예약 API
                  </div>

                  <div className="divide-y divide-border overflow-hidden rounded-lg border border-border bg-card">
                    <div className="px-3.5 py-2.5">
                      <div className="mb-0.5 flex items-center justify-between gap-2 text-xs">
                        <span className="font-semibold text-signal-check-failed">PR 리뷰 수정 요청</span>
                        <span className="font-mono text-muted-foreground">PR #7 · 김예준</span>
                      </div>
                      <p className="truncate text-sm text-foreground">
                        중복 예약 예외 응답 코드를 <code className="font-mono">409 Conflict</code>로 통일해 주세요.
                      </p>
                    </div>
                    <div className="px-3.5 py-2.5">
                      <div className="mb-0.5 flex items-center justify-between gap-2 text-xs">
                        <span className="font-semibold text-emphasis">카드 결정</span>
                        <span className="font-mono text-muted-foreground">#2 · 박서연</span>
                      </div>
                      <p className="truncate text-sm text-foreground">
                        애플리케이션 락 대신 DB 유니크 제약으로 동시성을 처리합니다.
                      </p>
                    </div>
                    <div className="px-3.5 py-2.5">
                      <div className="mb-0.5 flex items-center justify-between gap-2 text-xs">
                        <span className="font-semibold text-signal-context">인수인계 요약</span>
                        <span className="font-mono text-muted-foreground">어제 18:20 · 이도윤</span>
                      </div>
                      <p className="truncate text-sm text-foreground">
                        취소 제한 30분 검증 테스트 완료, 알림 재시도 구현이 남았습니다.
                      </p>
                    </div>
                  </div>
                </div>

                <div className="flex items-center justify-between gap-2 border-t border-border bg-muted px-3.5 py-1.5 font-mono text-xs text-muted-foreground">
                  <span className="truncate">원문 비전송 · 요약·결정만 주입</span>
                  <span className="shrink-0 whitespace-nowrap">Claude Code · Codex · Antigravity</span>
                </div>
              </div>

              <div className="order-1 min-w-0 md:order-2">
                <h2 className="text-[1.35rem] leading-[1.26] font-bold tracking-tight text-foreground sm:text-[1.7rem]">
                  다음 AI 세션에 어제의 맥락을 자동으로 건넵니다
                </h2>
                <p className="mt-3 text-[14.5px] leading-[1.65] text-foreground-2">
                  새 세션을 열면 <code className="font-mono">SessionStart</code> 훅이 연결된 작업 카드의 결정 사항, PR 리뷰 수정 요청, 인수인계 요약을 에이전트에 바로 주입합니다.
                </p>
                <ul className="mt-4 divide-y divide-border border-t border-b border-border text-[13.5px] text-foreground">
                  <li className="py-2">Claude Code · Codex · Antigravity에서 동일한 팀 맥락으로 바로 이어갑니다</li>
                  <li className="py-2">이전 세션 요약이나 PR 리뷰 코멘트를 매번 복사해 붙여 넣을 필요가 없습니다</li>
                </ul>
              </div>
            </div>
          </section>

          {/* 기능 3: 인터랙티브 ⌘K 검색 팔레트 */}
          <section className="border-t border-border bg-muted/50 py-12 sm:py-14">
            <div className="mx-auto grid max-w-[1020px] grid-cols-1 items-center gap-7 px-4 sm:px-8 md:grid-cols-[minmax(0,5fr)_minmax(0,7fr)] md:gap-10">
              <div className="min-w-0">
                <h2 className="text-[1.35rem] leading-[1.26] font-bold tracking-tight text-foreground sm:text-[1.7rem]">
                  이틀 전 AI가 왜 그렇게 고쳤는지 바로 찾습니다
                </h2>
                <p className="mt-3 text-[14.5px] leading-[1.65] text-foreground-2">
                  단축키 <code className="font-mono">⌘K</code>로 세션 요약, 직접 작업 커밋, 카드 대화, PR 리뷰를 단어와 파일명으로 즉시 찾습니다.
                </p>
                <ul className="mt-4 divide-y divide-border border-t border-b border-border text-[13.5px] text-foreground">
                  <li className="py-2">
                    PostgreSQL <code className="font-mono">pg_trgm</code> 부분 일치로 여러 낱말을 한 번에 검색합니다
                  </li>
                  <li className="py-2">파일 칩을 누르면 해당 파일의 수정 이력만 바로 모아 봅니다</li>
                </ul>
              </div>

              <div className="flex min-h-[316px] min-w-0 flex-col overflow-hidden rounded-xl border border-border bg-card shadow-sm md:h-[316px]">
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border bg-muted px-3.5 py-2.5">
                  <div className="flex min-w-0 items-center gap-2 text-base font-semibold text-foreground">
                    <kbd className="shrink-0 rounded-sm border border-input bg-card px-1.5 py-0.5 font-mono text-xs text-foreground-2">
                      ⌘K
                    </kbd>
                    <Search aria-hidden="true" className="size-3.5 shrink-0 text-muted-foreground" />
                    <span className="truncate">{searchDemo === 'overlap' ? '중복 예약' : 'Reservation.java'}</span>
                  </div>
                  <div className="flex shrink-0 items-center gap-1.5" role="group" aria-label="검색 예시 전환">
                    <button
                      type="button"
                      aria-pressed={searchDemo === 'overlap'}
                      onClick={() => setSearchDemo('overlap')}
                      className={cn(
                        'rounded-md border px-2 py-0.5 text-xs font-medium whitespace-nowrap transition-colors',
                        searchDemo === 'overlap'
                          ? 'border-emphasis bg-status-in-progress-bg font-semibold text-emphasis'
                          : 'border-border bg-card text-foreground-2 hover:text-foreground',
                      )}
                    >
                      중복 예약
                    </button>
                    <button
                      type="button"
                      aria-pressed={searchDemo === 'file'}
                      onClick={() => setSearchDemo('file')}
                      className={cn(
                        'rounded-md border px-2 py-0.5 text-xs font-medium whitespace-nowrap transition-colors',
                        searchDemo === 'file'
                          ? 'border-emphasis bg-status-in-progress-bg font-semibold text-emphasis'
                          : 'border-border bg-card text-foreground-2 hover:text-foreground',
                      )}
                    >
                      Reservation.java
                    </button>
                  </div>
                </div>

                {searchDemo === 'overlap' ? (
                  <div className="flex flex-1 flex-col gap-2.5 overflow-hidden bg-background p-3.5">
                    <div className="rounded-lg border border-emphasis bg-card px-3.5 py-2.5">
                      <div className="mb-1 flex items-center justify-between gap-2 text-xs text-muted-foreground">
                        <span className="truncate">세션 결정과 이유 · 박서연 (Codex)</span>
                        <span className="shrink-0 whitespace-nowrap">2일 전</span>
                      </div>
                      <div className="mb-1 text-base font-bold text-foreground">#2 스터디룸 예약 API — 동시성 처리 결정</div>
                      <p className="text-sm leading-relaxed text-foreground-2">
                        애플리케이션 락 대신 DB 유니크 제약으로{' '}
                        <mark className="rounded-sm bg-signal-unapproved-rule-bg px-1 font-semibold text-signal-unapproved-rule">
                          중복 예약
                        </mark>
                        을 막기로 결정. 다중 인스턴스에서도 안전하고 구현이 단순함.
                      </p>
                    </div>
                    <div className="rounded-lg border border-border bg-card px-3.5 py-2.5">
                      <div className="mb-1 flex items-center justify-between gap-2 text-xs text-muted-foreground">
                        <span className="truncate">PR 리뷰 · 김예준</span>
                        <span className="shrink-0 whitespace-nowrap">어제</span>
                      </div>
                      <div className="mb-1 text-base font-bold text-foreground">
                        PR #7 —{' '}
                        <mark className="rounded-sm bg-signal-unapproved-rule-bg px-1 font-semibold text-signal-unapproved-rule">
                          중복 예약
                        </mark>{' '}
                        예외 응답 코드 409 Conflict 통일
                      </div>
                      <p className="text-sm leading-relaxed text-foreground-2">
                        다음 AI 세션 시작 시 수정 요청 항목으로 자동 주입됨.
                      </p>
                    </div>
                  </div>
                ) : (
                  <div className="flex flex-1 flex-col gap-2.5 overflow-hidden bg-background p-3.5">
                    <div className="rounded-lg border border-emphasis bg-card px-3.5 py-2.5">
                      <div className="mb-1 flex items-center justify-between gap-2 text-xs text-muted-foreground">
                        <span className="truncate">파일 이력 · 세션 3건 · 직접 작업 2건</span>
                        <span className="shrink-0 whitespace-nowrap">최근 3일</span>
                      </div>
                      <div className="mb-1 font-mono text-base font-bold text-foreground">
                        <mark className="rounded-sm bg-signal-unapproved-rule-bg px-1 font-semibold text-signal-unapproved-rule">
                          Reservation.java
                        </mark>
                      </div>
                      <p className="text-sm leading-relaxed text-foreground-2">
                        김예준(Claude Code) 취소 제한 30분 추가 → 최하린(IntelliJ) 관리자 강제 취소 상태 추가.
                      </p>
                    </div>
                    <div className="rounded-lg border border-border bg-card px-3.5 py-2.5">
                      <div className="mb-1 flex items-center justify-between gap-2 text-xs text-muted-foreground">
                        <span className="truncate">아키텍처 검사 통과</span>
                        <span className="shrink-0 whitespace-nowrap tabular">오늘 14:10</span>
                      </div>
                      <div className="mb-1 text-base font-bold text-foreground">
                        Spring Modulith 경계 검사 · N+1 쿼리 테스트 통과
                      </div>
                      <p className="text-sm leading-relaxed text-foreground-2">연결된 작업 카드 #2 · #4</p>
                    </div>
                  </div>
                )}
              </div>
            </div>
          </section>

          {/* 기능 4: 공용 규칙 교차 승인 & 자동 안전장치 */}
          <section className="border-t border-border bg-background py-12 sm:py-14">
            <div className="mx-auto grid max-w-[1020px] grid-cols-1 items-center gap-7 px-4 sm:px-8 md:grid-cols-[minmax(0,7fr)_minmax(0,5fr)] md:gap-10">
              <div className="order-2 flex min-h-[316px] min-w-0 flex-col overflow-hidden rounded-xl border border-border bg-card shadow-sm md:order-1 md:h-[316px]">
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border bg-muted px-3.5 py-2 text-sm">
                  <div className="flex min-w-0 items-center gap-1.5 font-semibold text-foreground">
                    <ShieldAlert aria-hidden="true" className="size-3.5 shrink-0 text-signal-unapproved-rule" />
                    <span className="truncate">공용 규칙 변경</span>
                    <code className="shrink-0 font-mono text-xs text-muted-foreground">AGENTS.md</code>
                  </div>
                  <span className="shrink-0 rounded-full border border-signal-unapproved-rule-border bg-signal-unapproved-rule-bg px-2 py-0.5 text-xs font-semibold whitespace-nowrap text-signal-unapproved-rule">
                    교차 승인 대기
                  </span>
                </div>

                <div className="flex flex-1 flex-col justify-between gap-2.5 overflow-hidden bg-background p-3.5">
                  <div className="overflow-hidden rounded-lg border border-border bg-card">
                    <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border bg-muted/60 px-3 py-2 text-xs">
                      <span className="text-foreground-2">김예준(Claude Code) 수정 · 본인 승인 불가</span>
                      <span className="shrink-0 rounded-sm bg-emphasis px-2 py-0.5 font-semibold whitespace-nowrap text-primary-foreground">
                        승인하기 (박서연)
                      </span>
                    </div>
                    <div className="divide-y divide-border font-mono text-xs leading-relaxed">
                      <div className="truncate bg-signal-check-failed-bg px-3 py-1.5 text-signal-check-failed">
                        - 컨트롤러에서 Service와 Repository를 함께 호출한다
                      </div>
                      <div className="truncate bg-signal-check-passed-bg px-3 py-1.5 text-signal-check-passed">
                        + ..web.. 컨트롤러는 ..internal.. 및 Repository 직접 참조 금지
                      </div>
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-border bg-card px-3 py-2.5 text-xs">
                    <span className="font-semibold text-foreground">세션 끝 자동 안전장치</span>
                    <div className="flex flex-wrap items-center gap-1.5">
                      <span className="rounded-full border border-signal-check-passed-border bg-signal-check-passed-bg px-2 py-0.5 font-semibold whitespace-nowrap text-signal-check-passed">
                        아키텍처 경계 통과
                      </span>
                      <span className="rounded-full bg-signal-n-plus-one-bg px-2 py-0.5 font-semibold whitespace-nowrap text-signal-n-plus-one">
                        N+1 의심 0건
                      </span>
                      <span className="rounded-full border border-border bg-muted px-2 py-0.5 font-medium whitespace-nowrap text-foreground-2">
                        위험 git 차단 켜짐
                      </span>
                    </div>
                  </div>
                </div>

                <div className="flex items-center justify-between gap-2 border-t border-border bg-muted px-3.5 py-1.5 font-mono text-xs text-muted-foreground">
                  <span className="truncate">.teamai/standards.md 기준</span>
                  <span className="shrink-0 whitespace-nowrap">Spring Modulith · ArchUnit</span>
                </div>
              </div>

              <div className="order-1 min-w-0 md:order-2">
                <h2 className="text-[1.35rem] leading-[1.26] font-bold tracking-tight text-foreground sm:text-[1.7rem]">
                  공용 규칙은 팀원이 교차 승인하고, 경계와 N+1은 자동 검사합니다
                </h2>
                <p className="mt-3 text-[14.5px] leading-[1.65] text-foreground-2">
                  <code className="font-mono">AGENTS.md</code>나 <code className="font-mono">.teamai/standards.md</code>가 바뀌면 변경 전후 diff를 띄우고, 고친 사람이 아닌 다른 팀원이 승인해야 반영됩니다.
                </p>
                <ul className="mt-4 divide-y divide-border border-t border-b border-border text-[13.5px] text-foreground">
                  <li className="py-2">세션 끝마다 Spring Modulith 경계 위반과 N+1 쿼리 의심을 자동 검사합니다</li>
                  <li className="py-2">
                    <code className="font-mono">git reset --hard</code>·강제 push 같은 위험 명령은 훅에서 실행 전 차단합니다
                  </li>
                </ul>
              </div>
            </div>
          </section>

          {/* 전체 협업 기능 한눈에 보기 (타이포 3열 목록) */}
          <section className="border-t border-border bg-muted/50 py-12 sm:py-14">
            <div className="mx-auto max-w-[1020px] px-4 sm:px-8">
              <h2 className="text-[1.35rem] leading-[1.26] font-bold tracking-tight text-foreground sm:text-[1.7rem]">
                협업의 모든 흐름을 한 곳에 모았습니다
              </h2>
              <p className="mt-2 max-w-[58ch] text-[14.5px] leading-[1.6] text-foreground-2">
                계획판과 알림부터 AI 미사용 팀원 지원, GitHub 연동, 데이터 관리까지 팀에 필요한 도구가 모두 들어 있습니다.
              </p>

              <div className="mt-7 grid grid-cols-1 gap-x-8 gap-y-6 sm:grid-cols-2 lg:grid-cols-3">
                <div className="border-t border-border pt-4">
                  <h3 className="text-lg font-bold text-foreground">계획판 &amp; 작업 카드</h3>
                  <p className="mt-1.5 text-[13.5px] leading-[1.6] text-foreground-2">
                    <code className="font-mono">@멘션</code> 답장, 인수인계 받기, 60초 되돌리기, 카드 예정 파일 범위를 한 화면에서 관리합니다.
                  </p>
                </div>
                <div className="border-t border-border pt-4">
                  <h3 className="text-lg font-bold text-foreground">디스코드 알림 &amp; 매일 팀 요약</h3>
                  <p className="mt-1.5 text-[13.5px] leading-[1.6] text-foreground-2">
                    파일 겹침, 규칙 승인 요청, 검사 실패를 디스코드로 즉시 알리고 매일 정해진 시각에 팀 요약을 보냅니다.
                  </p>
                </div>
                <div className="border-t border-border pt-4">
                  <h3 className="text-lg font-bold text-foreground">팀·키 관리 &amp; AI 미사용 지원</h3>
                  <p className="mt-1.5 text-[13.5px] leading-[1.6] text-foreground-2">
                    에이전트 &lsquo;AI 안 씀&rsquo; 등록, 키 파일(<code className="font-mono">.json</code>) 내려받기, 팀원 내보내기, 키트 버전 갱신 경고를 제공합니다.
                  </p>
                </div>
                <div className="border-t border-border pt-4">
                  <h3 className="text-lg font-bold text-foreground">아키텍처·N+1 &amp; 위험 git 차단</h3>
                  <p className="mt-1.5 text-[13.5px] leading-[1.6] text-foreground-2">
                    모듈 경계와 N+1 쿼리 의심을 자동 검사하고, <code className="font-mono">reset --hard</code>·강제 push를 훅에서 막습니다.
                  </p>
                </div>
                <div className="border-t border-border pt-4">
                  <h3 className="text-lg font-bold text-foreground">GitHub Actions 연동</h3>
                  <p className="mt-1.5 text-[13.5px] leading-[1.6] text-foreground-2">
                    PR마다 팀 작업 요약 코멘트를 남기고, PR 리뷰 코멘트를 카드 대화와 다음 AI 세션으로 자동 전달합니다.
                  </p>
                </div>
                <div className="border-t border-border pt-4">
                  <h3 className="text-lg font-bold text-foreground">프라이버시 &amp; 데이터 관리</h3>
                  <p className="mt-1.5 text-[13.5px] leading-[1.6] text-foreground-2">
                    원문 기본 비전송, 이중 비밀 마스킹, 감사 기록 90일 보관, <code className="font-mono">zip</code> 내보내기 및 30일 유예 삭제를 지원합니다.
                  </p>
                </div>
              </div>
            </div>
          </section>

          {/* 보안 원칙 3열 타이포 스트립 */}
          <section id="trust-sec" className="border-t border-border bg-background py-12">
            <div className="mx-auto max-w-[1020px] px-4 sm:px-8">
              <h2 className="text-[1.35rem] leading-[1.26] font-bold tracking-tight text-foreground sm:text-[1.7rem]">
                팀 데이터를 다루는 기본 원칙
              </h2>
              <div className="mt-6 grid grid-cols-1 gap-6 md:grid-cols-3 md:gap-7">
                <div>
                  <h3 className="text-lg font-bold text-foreground">원문 기본 비전송</h3>
                  <p className="mt-1.5 text-[13.5px] leading-[1.6] text-foreground-2">
                    프롬프트 원문은 기본으로 서버에 보내지 않습니다. 본인이 공유를 켠 경우에만 팀 내에서 함께 봅니다.
                  </p>
                </div>
                <div>
                  <h3 className="text-lg font-bold text-foreground">이중 비밀 마스킹</h3>
                  <p className="mt-1.5 text-[13.5px] leading-[1.6] text-foreground-2">
                    API 키, 토큰, 비밀번호 패턴은 로컬 훅 전송 전과 서버 저장 시 두 번 <code className="font-mono">[REDACTED]</code>로 가립니다.
                  </p>
                </div>
                <div>
                  <h3 className="text-lg font-bold text-foreground">내보내기 및 30일 유예 삭제</h3>
                  <p className="mt-1.5 text-[13.5px] leading-[1.6] text-foreground-2">
                    모든 팀 기록을 zip으로 내려받을 수 있고, 감사 기록을 90일간 보관하며 삭제 후 30일 내 복구를 지원합니다.
                  </p>
                </div>
              </div>
            </div>
          </section>

          {/* 마지막 CTA 줄 */}
          <section className="border-t border-border bg-muted/50 py-10 sm:py-12">
            <div className="mx-auto flex max-w-[1020px] flex-col items-start justify-between gap-4 px-4 sm:flex-row sm:items-center sm:px-8">
              <div>
                <h2 className="text-xl font-bold tracking-tight text-foreground">지금 팀 작업 공간을 시작하세요</h2>
                <p className="mt-1 text-sm text-foreground-2">
                  발급받은 키로 바로 들어가거나 새 팀을 만들어 팀원에게 키를 나눌 수 있습니다.
                </p>
              </div>
              <Button
                type="button"
                size="lg"
                onClick={() => openStart('connect')}
                className="h-10 shrink-0 whitespace-nowrap bg-emphasis px-5 text-base font-semibold text-primary-foreground hover:opacity-90"
              >
                시작하기
              </Button>
            </div>
          </section>
        </main>
      ) : (
        /* 분리된 시작하기 뷰 */
        <main className="mx-auto max-w-[1020px] px-4 py-10 sm:px-8 sm:py-14">
          <div className="mx-auto w-full max-w-[440px]">
            <button
              type="button"
              onClick={() => navigateView('landing')}
              className="mb-5 inline-flex items-center gap-1.5 text-sm font-medium text-foreground-2 transition-colors hover:text-foreground"
            >
              <ArrowLeft aria-hidden="true" className="size-4" />
              <span>소개 화면으로 돌아가기</span>
            </button>

            <div className="rounded-xl border border-border bg-card p-6 sm:p-7">
            <h1 className="text-xl font-bold tracking-tight text-foreground">팀 작업 공간 시작하기</h1>
            <p className="mt-1.5 text-sm text-foreground-2">발급받은 키로 접속하거나 새 팀을 만들 수 있습니다.</p>

            <div className="my-4 flex gap-1 rounded-md bg-muted p-1" role="tablist" aria-label="접속 방식 선택">
              <button
                type="button"
                role="tab"
                aria-selected={mode === 'connect'}
                className={tabClass(mode === 'connect')}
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
                className={tabClass(mode === 'create')}
                onClick={() => {
                  setMode('create');
                  setError(null);
                }}
              >
                새 팀 만들기
              </button>
            </div>

            {displayError && <ErrorAlert className="mb-3">{displayError}</ErrorAlert>}
            {restored && (
              <SuccessAlert className="mb-3">{restored} 팀을 되살렸어요. 모든 키를 다시 쓸 수 있어요.</SuccessAlert>
            )}
            {mode === 'connect' && restorable && (
              <Button
                type="button"
                variant="outline"
                className="mb-3 self-start"
                disabled={loading}
                onClick={handleRestore}
              >
                {loading ? '되살리는 중…' : '이 팀 되살리기'}
              </Button>
            )}

            {mode === 'connect' ? (
              <form key="connect-form" onSubmit={handleConnectSubmit} className="flex flex-col gap-3">
                <div className="flex flex-col gap-1.5">
                  <Label htmlFor="connect-key">팀 키 또는 개인 키</Label>
                  <Input
                    id="connect-key"
                    type="password"
                    className="font-mono"
                    value={keyInput}
                    onChange={(e) => setKeyInput(e.target.value)}
                    placeholder="tai_t_... 또는 tai_m_..."
                    autoComplete="off"
                  />
                </div>
                <p className="text-sm text-muted-foreground">
                  팀 키는 팀원·설정 관리, 개인 키는 내 작업·팀 기록 조회에 사용합니다.
                </p>
                <Button
                  type="submit"
                  disabled={loading}
                  className="bg-emphasis text-primary-foreground hover:opacity-90"
                >
                  {loading ? '확인 중…' : '접속하기'}
                </Button>
              </form>
            ) : createdTeam ? (
              <div className="flex flex-col gap-3">
                <SuccessAlert>
                  <strong>{createdTeam.name}</strong> 팀이 만들어졌습니다. 아래 팀 키는 지금 한 번만 표시되니 안전한 곳에
                  보관해 주세요.
                </SuccessAlert>
                <SecretBox
                  label="팀 키 (1회 표시)"
                  value={createdTeam.teamKey}
                  actions={
                    <>
                      <Button type="button" variant="outline" size="sm" onClick={() => copyText(createdTeam.teamKey)}>
                        {copied ? <Check aria-hidden="true" className="size-3.5" /> : <Copy aria-hidden="true" className="size-3.5" />}
                        {copied ? '복사됨' : '팀 키 복사'}
                      </Button>
                      <Button type="button" variant="outline" size="sm" onClick={() => downloadTeamKeyFile(createdTeam)}>
                        <Download aria-hidden="true" className="size-3.5" />
                        키 파일 내려받기
                      </Button>
                      <Button
                        type="button"
                        size="sm"
                        onClick={() => onConnect(createdTeam.teamKey)}
                        className="bg-emphasis text-primary-foreground hover:opacity-90"
                      >
                        이 팀 키로 바로 들어가기
                      </Button>
                    </>
                  }
                />
              </div>
            ) : (
              <form key="create-form" onSubmit={handleCreateSubmit} className="flex flex-col gap-3">
                <div className="flex flex-col gap-1.5">
                  <Label htmlFor="create-team-name">팀 이름</Label>
                  <Input
                    id="create-team-name"
                    type="text"
                    maxLength={100}
                    value={teamName}
                    onChange={(e) => setTeamName(e.target.value)}
                    placeholder="예: 캡스톤 · 스터디룸 예약"
                  />
                </div>
                <p className="text-sm text-muted-foreground">
                  생성 직후 팀 키(<code className="font-mono">tai_t_...</code>)를 복사하거나 키 파일(.json)로 내려받을 수 있습니다.
                </p>
                <Button
                  type="submit"
                  disabled={loading}
                  className="bg-emphasis text-primary-foreground hover:opacity-90"
                >
                  {loading ? '생성 중…' : '새 팀 만들기'}
                </Button>
              </form>
            )}

            <div className="mt-4 flex flex-wrap items-center justify-between gap-2 border-t border-border pt-3.5 text-xs text-muted-foreground">
              <span>원문 기본 비전송 · 이중 마스킹</span>
              <button
                type="button"
                onClick={() => {
                  setMode('connect');
                  document.getElementById('connect-key')?.focus();
                }}
                className="underline underline-offset-2 hover:text-foreground"
              >
                삭제 예정 팀 되살리기
              </button>
            </div>
          </div>
          </div>
        </main>
      )}
    </div>
  );
}
