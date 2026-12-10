import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, onTestFinished, vi } from 'vitest';
import { optionNames } from './test/select';
import { App } from './App';
import { CardThreadPanel } from './components/CardThreadPanel';
import { connectionState } from './components/MemberConnectionList';
import type { MemberInfo } from './types';

/** ui/02 편의성 재점검: 나간 팀원 흔적, 팀원별 연결 상태, 화면별 코드 나누기, 바로가기·좁은 화면 메뉴. */

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const TEAM = { id: 'team-1', name: '정리팀', createdAt: '2026-11-24T00:00:00Z' };
const yejun: MemberInfo = { id: 'm1', teamId: 'team-1', name: '김예준', agent: 'claude-code', createdAt: '', keyPrefix: 'tai_m_ab', keyIssuedAt: '' };
const seo: MemberInfo = { id: 'm2', teamId: 'team-1', name: '박서연', agent: 'codex', createdAt: '', keyPrefix: 'tai_m_cd', keyIssuedAt: '' };
const gone: MemberInfo = { id: 'm9', teamId: 'team-1', name: '나간이', agent: 'claude-code', createdAt: '', keyPrefix: null, keyIssuedAt: null, removedAt: '2026-11-30T00:00:00Z' };

const recent = new Date(Date.now() - 5 * 60 * 1000).toISOString();

/** 서버 흉내: 기본 팀원 목록은 나간 팀원까지, `?current=true`와 기록 수신 상태는 지금 팀원만(서버가 거른다). */
function mockServer(kind: 'TEAM' | 'MEMBER' = 'TEAM') {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = String(input);
    if (url === '/api/me') return json({ kind, team: TEAM, member: kind === 'MEMBER' ? yejun : null });
    if (url === '/api/teams/team-1/members') return json([yejun, seo, gone]);
    if (url === '/api/teams/team-1/members?current=true') return json([yejun, seo]);
    if (url === '/api/teams/team-1/record-status') {
      return json([
        { memberId: 'm1', diagnosticAt: null, gitAt: recent, intellijAt: null, aiAt: recent, unknownAt: null },
        { memberId: 'm2', diagnosticAt: recent, gitAt: null, intellijAt: null, aiAt: null, unknownAt: null },
      ]);
    }
    if (url.endsWith('/home')) {
      return json({ viewer: { kind, memberId: null, memberName: null }, memberCount: 2, workingCount: 0, people: [], overlaps: [], inbox: [], myCards: [], records: [] });
    }
    if (url.endsWith('/rules')) return json({ pending: [], files: [] });
    if (url.includes('/working-now')) return json({ entries: [], files: [], lookup: null });
    if (url.endsWith('/github')) return json({ repository: null, newIssueUrl: null, ready: false });
    if (url.endsWith('/integration-key')) return json({ active: false, prefix: null, createdAt: null });
    if (url.endsWith('/observability')) return json({ mode: 'OFF' });
    if (url.endsWith('/digest') || url.endsWith('/alerts')) return json({ configured: false });
    return json([]);
  });
}

function nav() {
  return screen.getByRole('navigation', { name: '주요 메뉴' });
}

async function openSettings(tab: string) {
  fireEvent.click(within(nav()).getByRole('button', { name: '설정' }));
  const settings = await screen.findByRole('navigation', { name: '설정 메뉴' });
  fireEvent.click(within(settings).getByRole('button', { name: tab }));
}

describe('나간 팀원 흔적', () => {
  beforeEach(() => localStorage.clear());
  afterEach(() => {
    vi.restoreAllMocks();
    window.history.replaceState(null, '', '/');
  });

  it('카드 담당자 고르기와 팀 기록 거르기의 사람 목록에 나간 팀원이 없다', async () => {
    mockServer('TEAM');
    render(<App />);
    await screen.findByRole('heading', { level: 1 });
    fireEvent.click(within(nav()).getByRole('button', { name: '계획판' }));
    const names = await optionNames(await screen.findByRole('combobox', { name: '담당자' }));
    expect(names.some((n) => n?.includes('김예준'))).toBe(true);
    expect(names.some((n) => n?.includes('나간이'))).toBe(false);

    fireEvent.click(within(nav()).getByRole('button', { name: '팀 기록' }));
    const filter = await screen.findByRole('group', { name: '팀원 필터' });
    expect(within(filter).getByText('박서연')).toBeInTheDocument();
    expect(within(filter).queryByText('나간이')).toBeNull();
  });

  it('시작하기와 기록 연결 확인은 지금 팀원별 연결 상태를 보이고, 문제 있는 팀원에게 다시 설정 명령을 복사한다', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.assign(navigator, { clipboard: { writeText } });
    mockServer('TEAM');
    render(<App />);
    await screen.findByRole('heading', { level: 1 });

    await openSettings('시작하기');
    const list = await screen.findByRole('region', { name: '팀원별 연결 상태' });
    const rows = await within(list).findAllByRole('listitem');
    expect(rows).toHaveLength(2);
    expect(list.textContent).not.toContain('나간이');
    expect(within(rows[0]).getByText('연결됨')).toBeInTheDocument();
    expect(rows[0].textContent).toContain('Claude Code, Git');
    expect(within(rows[0]).queryByRole('button', { name: /다시 설정 명령 복사/ })).toBeNull();
    expect(within(rows[1]).getByText('진단만 도착')).toBeInTheDocument();
    fireEvent.click(within(rows[1]).getByRole('button', { name: '박서연 다시 설정 명령 복사' }));
    await waitFor(() => expect(writeText).toHaveBeenCalledTimes(1));
    expect(writeText.mock.calls[0][0]).toContain("--key-file '~/Downloads/teamai-key-박서연.txt'");
    expect(await within(rows[1]).findByText('복사됨')).toBeInTheDocument();

    await openSettings('기록 연결 확인');
    const again = await screen.findByRole('region', { name: '팀원별 연결 상태' });
    expect(await within(again).findAllByRole('listitem')).toHaveLength(2);
  });

  it('카드 대화의 @부르기 후보에 나간 팀원이 없고, 나간 팀원의 지난 댓글에는 표시가 붙는다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      json({
        cardId: 'k',
        cardNumber: 1,
        items: [
          { kind: 'COMMENT', at: recent, memberName: '나간이', comment: { id: 'c1', memberId: 'm9', memberName: '나간이', body: '예전 댓글', createdAt: recent, editedAt: null, mine: false, mentions: [] } },
        ],
      }),
    );
    render(<CardThreadPanel cardId="k" accessKey="tai_m_x" canWrite members={[yejun, seo, gone]} mentionCandidates={[yejun, seo]} defaultOpen />);
    const comment = await screen.findByRole('listitem', { name: '나간이의 댓글' });
    expect(within(comment).getByText('나간 팀원')).toBeInTheDocument();
    const box = screen.getByLabelText('댓글 쓰기') as HTMLTextAreaElement;
    fireEvent.change(box, { target: { value: '@', selectionStart: 1 } });
    const options = within(screen.getByRole('listbox', { name: '부를 팀원' })).getAllByRole('option');
    // 지금 팀원 + 맨 끝의 @전체(팀 채널). 나간 팀원은 없다.
    expect(options.map((o) => o.textContent)).toEqual(['@김예준', '@박서연', '@전체팀 채널']);
  });

  it('연결 상태: 실제 기록이 없으면 기록 없음, 진단 뒤 새 기록이 없으면 기다림, 7일 넘으면 조용함', () => {
    const base = { memberId: 'x', diagnosticAt: null, gitAt: null, intellijAt: null, aiAt: null, unknownAt: null };
    const now = Date.parse('2026-12-01T12:00:00Z');
    expect(connectionState(base, now)).toBe('none');
    expect(connectionState({ ...base, diagnosticAt: '2026-12-01T10:00:00Z' }, now)).toBe('diagnostic-only');
    expect(connectionState({ ...base, diagnosticAt: '2026-12-01T10:00:00Z', gitAt: '2026-12-01T09:00:00Z' }, now)).toBe('waiting');
    expect(connectionState({ ...base, gitAt: '2026-11-20T09:00:00Z' }, now)).toBe('quiet');
    expect(connectionState({ ...base, aiAt: '2026-12-01T11:00:00Z' }, now)).toBe('ok');
  });
});

describe('화면별 코드 나누기와 키보드', () => {
  beforeEach(() => localStorage.clear());
  afterEach(() => {
    vi.restoreAllMocks();
    window.history.replaceState(null, '', '/');
  });

  it('나눠 받은 화면이 모두 열린다', async () => {
    mockServer('TEAM');
    render(<App />);
    await screen.findByRole('heading', { level: 1 });
    fireEvent.click(within(nav()).getByRole('button', { name: '계획판' }));
    expect(await screen.findByText('새 작업 카드')).toBeInTheDocument();
    fireEvent.click(within(nav()).getByRole('button', { name: '팀 기록' }));
    expect(await screen.findByRole('group', { name: '팀원 필터' })).toBeInTheDocument();
    // 기록 검색(search/01)도 나눠 받는다.
    fireEvent.click(within(screen.getByRole('navigation', { name: '팀 기록 메뉴' })).getByRole('button', { name: '검색' }));
    expect(await screen.findByRole('search', { name: '기록 검색' })).toBeInTheDocument();
    fireEvent.click(within(nav()).getByRole('button', { name: '공용 규칙' }));
    expect(await screen.findByRole('heading', { level: 1, name: /공용 규칙/ })).toBeInTheDocument();
    fireEvent.click(within(nav()).getByRole('button', { name: '자료실' }));
    expect(await screen.findByRole('article', { name: 'team-ai 설명서' })).toBeInTheDocument();
    await openSettings('팀·키 관리');
    expect(await screen.findByRole('heading', { name: /팀원 목록/ })).toBeInTheDocument();
    await openSettings('기록 연결 확인');
    expect(await screen.findByRole('heading', { name: '기록 연결 확인' })).toBeInTheDocument();
    await openSettings('시작하기');
    expect(await screen.findByRole('heading', { name: '시작하기' })).toBeInTheDocument();
    // 감사 기록(ops/01)도 나눠 받는다(팀 키에서만 메뉴가 보인다).
    await openSettings('감사 기록');
    expect(await screen.findByRole('heading', { name: '감사 기록' })).toBeInTheDocument();
  });

  it('화면마다 제목(h1)이 하나씩 있다: 본문 바로가기 뒤 화면 이름부터 읽힌다', async () => {
    mockServer('TEAM');
    render(<App />);
    await screen.findByRole('heading', { level: 1 });
    const h1 = () => screen.getAllByRole('heading', { level: 1 }).map((h) => h.textContent);
    fireEvent.click(within(nav()).getByRole('button', { name: '팀 기록' }));
    await screen.findByRole('heading', { level: 1, name: '팀 기록' });
    expect(h1()).toEqual(['팀 기록']);
    fireEvent.click(within(screen.getByRole('navigation', { name: '팀 기록 메뉴' })).getByRole('button', { name: '검색' }));
    await screen.findByRole('heading', { level: 1, name: '기록 검색' });
    expect(h1()).toEqual(['기록 검색']);
    fireEvent.click(within(nav()).getByRole('button', { name: '계획판' }));
    await screen.findByRole('heading', { level: 1, name: '계획판' });
    expect(h1()).toEqual(['계획판']);
    await openSettings('기록 연결 확인');
    await screen.findByRole('heading', { level: 1, name: '설정' });
    expect(h1()).toEqual(['설정']);
  });

  it('좁은 화면 팀 기록에서 세션을 누르면 목록 아래 자세히 칸으로 내려간다', async () => {
    mockServer('TEAM');
    const scroll = vi.fn();
    const originalScroll = Element.prototype.scrollIntoView;
    const originalMatch = window.matchMedia;
    Element.prototype.scrollIntoView = scroll;
    window.matchMedia = vi.fn().mockReturnValue({ matches: false }) as unknown as typeof window.matchMedia;
    onTestFinished(() => {
      Element.prototype.scrollIntoView = originalScroll;
      window.matchMedia = originalMatch;
    });
    const { TeamTimelineTab } = await import('./components/TeamTimelineTab');
    vi.mocked(globalThis.fetch).mockImplementation(async (input) => {
      const url = String(input);
      if (url.includes('/api/sessions/')) return json({ message: '없음' }, 404);
      if (url.includes('/sessions')) {
        return json([
          { id: 's1', sessionId: 'x', memberId: 'm1', memberName: '김예준', agent: 'claude-code', startedAt: recent, endedAt: null,
            closed: false, lastEventAt: recent, promptCount: 0, toolCount: 0, testsPassed: 0, testsFailed: 0, lastTestResult: null,
            summary: null, summaryAt: null, changedFiles: [] },
        ]);
      }
      return json([]);
    });
    const me = { kind: 'TEAM' as const, team: TEAM, member: null };
    render(<TeamTimelineTab me={me} accessKey="" members={[yejun]} />);
    const list = await screen.findByLabelText('세션 목록');
    fireEvent.click(await within(list).findByRole('button', { name: /김예준/ }));
    expect(scroll).toHaveBeenCalled();
  });

  it('맨 앞의 본문 바로가기가 본문을 가리킨다', async () => {
    mockServer('MEMBER');
    render(<App />);
    await screen.findByRole('heading', { level: 1 });
    const skip = screen.getByRole('link', { name: '본문 바로가기' });
    expect(skip).toHaveAttribute('href', '#main-content');
    expect(screen.getByRole('main')).toHaveAttribute('id', 'main-content');
  });

  it('좁은 화면 메뉴는 열면 첫 항목으로 포커스가 가고, Esc로 닫으면 메뉴 단추로 돌아온다', async () => {
    mockServer('MEMBER');
    render(<App />);
    await screen.findByRole('heading', { level: 1 });
    const toggle = screen.getByRole('button', { name: '메뉴' });
    fireEvent.click(toggle);
    const menu = screen.getByRole('navigation', { name: '주요 메뉴(접힘)' });
    await waitFor(() => expect(within(menu).getByRole('button', { name: '오늘' })).toHaveFocus());
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('navigation', { name: '주요 메뉴(접힘)' })).toBeNull();
    expect(toggle).toHaveFocus();
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
  });
});
