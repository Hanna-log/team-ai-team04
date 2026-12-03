import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';
import { ThemeProvider } from './theme';

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const session = {
  id: 'pk-1',
  sessionId: 's-1',
  memberId: 'm1',
  memberName: '김예준',
  agent: 'claude-code',
  startedAt: '2026-12-01T00:00:00Z',
  endedAt: null,
  closed: true,
  lastEventAt: '2026-12-01T01:00:00Z',
  promptCount: 1,
  toolCount: 2,
  testsPassed: 0,
  testsFailed: 0,
  lastTestResult: null,
  summary: '토큰 재발급 API 추가',
  summaryAt: null,
  changedFiles: ['src/auth/TokenService.java'],
  structured: null,
  cardId: null,
  durationSeconds: 60,
  archCheck: null,
  commit: null,
};

function searchResponse(url: string) {
  const q = new URL(url, 'http://x').searchParams.get('q');
  if (q !== '토큰') return { items: [], nextCursor: null };
  return {
    items: [
      {
        kind: 'session',
        id: 'h1',
        at: '2026-12-01T01:00:00Z',
        memberId: 'm1',
        memberName: '김예준',
        memberLeft: false,
        actor: null,
        title: '토큰 재발급 API 추가',
        field: 'summary',
        snippet: '토큰 재발급 API 추가',
        highlights: [{ start: 0, end: 2 }],
        files: [],
        fileCount: 0,
        target: { sessionPk: 'pk-1', cardId: null, cardNumber: null, commitHash: null, prNumber: null, prUrl: null },
      },
    ],
    nextCursor: null,
  };
}

function mockServer() {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = String(input);
    if (url === '/api/me') {
      return json({
        kind: 'MEMBER',
        team: { id: 'team-1', name: '메뉴팀', createdAt: '2026-11-24T00:00:00Z' },
        member: { id: 'm1', name: '김예준', agent: 'claude-code' },
      });
    }
    if (url.endsWith('/members')) return json([{ id: 'm1', name: '김예준', agent: 'claude-code' }]);
    if (url.endsWith('/rules')) {
      return json({ pending: [{ versionId: 'v1', path: 'AGENTS.md', versionNo: 2, memberName: '서연', occurredAt: '2026-12-01T00:00:00Z', status: 'PENDING' }], files: [] });
    }
    if (url.endsWith('/home')) {
      return json({ viewer: { kind: 'MEMBER', memberId: 'm1', memberName: '김예준' }, memberCount: 1, workingCount: 0, people: [], overlaps: [], inbox: [], myCards: [], records: [] });
    }
    if (url.includes('/working-now')) return json({ entries: [], files: [], lookup: null });
    if (url.includes('/search?')) return json(searchResponse(url));
    if (url.includes('/sessions?')) return json([session]);
    if (url === '/api/sessions/pk-1') {
      return json({
        session,
        owner: true,
        files: [{ path: 'src/auth/TokenService.java', changeCount: 2, lastChangedAt: '2026-12-01T01:00:00Z' }],
        testRuns: [],
        events: [],
      });
    }
    if (url.endsWith('/github')) return json({ repository: null, newIssueUrl: null, ready: false });
    return json([]);
  });
}

function nav() {
  return screen.getByRole('navigation', { name: '주요 메뉴' });
}

describe('위 가로 메뉴와 빠른 이동', () => {
  beforeEach(() => {
    localStorage.clear();
    mockServer();
  });
  afterEach(() => {
    vi.restoreAllMocks();
    window.history.replaceState(null, '', '/');
  });

  it('로그인 후 기본 화면은 오늘이고 공용 규칙 옆에 승인 대기 수를 보인다', async () => {
    render(<App />);
    expect(await screen.findByRole('heading', { level: 1, name: /김예준 님/ })).toBeInTheDocument();
    expect(within(nav()).getByRole('button', { name: '오늘' })).toHaveAttribute('aria-current', 'page');
    await waitFor(() => expect(within(nav()).getByRole('button', { name: '공용 규칙 1 승인 대기' })).toBeInTheDocument());
    fireEvent.click(within(nav()).getByRole('button', { name: '계획판' }));
    expect(within(nav()).getByRole('button', { name: '계획판' })).toHaveAttribute('aria-current', 'page');
    expect(await screen.findByText('새 작업 카드')).toBeInTheDocument();
  });

  it('기존 ?tab= 링크는 새 메뉴에서도 그 화면을 연다', async () => {
    window.history.replaceState(null, '', '/?tab=now');
    const first = render(<App />);
    expect(await screen.findByRole('group', { name: '보기 방식' })).toBeInTheDocument();
    expect(within(nav()).getByRole('button', { name: '오늘' })).toHaveAttribute('aria-current', 'page');
    first.unmount();

    window.history.replaceState(null, '', '/?tab=team');
    const second = render(<App />);
    await screen.findByRole('navigation', { name: '설정 메뉴' });
    expect(within(nav()).getByRole('button', { name: '설정' })).toHaveAttribute('aria-current', 'page');
    expect(within(screen.getByRole('navigation', { name: '설정 메뉴' })).getByRole('button', { name: '팀·키 관리' })).toHaveAttribute('aria-current', 'page');
    second.unmount();

    window.history.replaceState(null, '', '/?tab=board');
    render(<App />);
    expect(await screen.findByText('새 작업 카드')).toBeInTheDocument();
  });

  it('⌘K로 빠른 이동 창을 열어 화면을 옮기고, Esc로 닫으면 포커스가 돌아온다', async () => {
    render(<App />);
    await screen.findByRole('heading', { level: 1, name: /김예준 님/ });
    const opener = screen.getByRole('button', { name: /^기록 검색·화면 이동/ });
    opener.focus();
    fireEvent.keyDown(window, { key: 'k', metaKey: true });
    const dialog = await screen.findByRole('dialog', { name: '빠른 이동' });
    const input = within(dialog).getByRole('combobox', { name: '검색어나 이동할 곳' });
    expect(input).toHaveFocus();
    for (const label of ['오늘', '계획판', '팀 기록', '기록 검색', '공용 규칙', '자료실', '설정', '새 카드']) {
      expect(within(dialog).getByRole('option', { name: new RegExp(label) })).toBeInTheDocument();
    }

    fireEvent.keyDown(input, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(opener).toHaveFocus();

    fireEvent.keyDown(window, { key: 'k', ctrlKey: true });
    const again = await screen.findByRole('dialog', { name: '빠른 이동' });
    fireEvent.change(within(again).getByRole('combobox'), { target: { value: '자료' } });
    fireEvent.keyDown(within(again).getByRole('combobox'), { key: 'Enter' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(within(nav()).getByRole('button', { name: '자료실' })).toHaveAttribute('aria-current', 'page');
  });

  it('C 단축키는 계획판 새 카드 제목 칸으로 가고, 입력 칸 안에서는 동작하지 않는다', async () => {
    render(<App />);
    await screen.findByRole('heading', { level: 1, name: /김예준 님/ });
    fireEvent.keyDown(document.body, { key: 'c' });
    const title = await screen.findByLabelText('카드 제목');
    await waitFor(() => expect(title).toHaveFocus());

    // 설명 칸에 글을 쓰다가 c를 눌러도 제목 칸으로 튀지 않는다.
    const description = screen.getByLabelText('설명');
    description.focus();
    fireEvent.keyDown(description, { key: 'c' });
    await new Promise((r) => setTimeout(r, 20));
    expect(description).toHaveFocus();
  });

  it('위 메뉴 단추의 접근 이름은 보이는 글자를 담는다(WCAG 2.5.3)', async () => {
    render(
      <ThemeProvider>
        <App />
      </ThemeProvider>,
    );
    await screen.findByRole('heading', { level: 1, name: /김예준 님/ });
    const theme = screen.getByRole('button', { name: '어둡게' });
    expect(theme).not.toHaveAttribute('aria-label');
    fireEvent.click(theme);
    expect(screen.getByRole('button', { name: '밝게' })).toBeInTheDocument();
    const quick = screen.getByRole('button', { name: /^기록 검색·화면 이동 (⌘K|Ctrl K)$/ });
    expect(quick.textContent).toContain('기록 검색·화면 이동');
    expect(screen.getByRole('button', { name: '키 변경(로그아웃)' })).toBeInTheDocument();
  });

  it('한 글자 단축키는 설정에서 끄면 C가 동작하지 않고, 브라우저에 기억된다', async () => {
    const first = render(<App />);
    await screen.findByRole('heading', { level: 1, name: /김예준 님/ });
    fireEvent.click(within(nav()).getByRole('button', { name: '설정' }));
    const toggle = await screen.findByRole('checkbox', { name: '한 글자 단축키 켜기(C로 새 카드)' });
    expect(toggle).toBeChecked();
    fireEvent.click(toggle);
    expect(toggle).not.toBeChecked();
    expect(localStorage.getItem('teamai_single_key_shortcuts')).toBe('off');

    fireEvent.keyDown(document.body, { key: 'c' });
    await new Promise((r) => setTimeout(r, 20));
    expect(within(nav()).getByRole('button', { name: '설정' })).toHaveAttribute('aria-current', 'page');
    expect(screen.queryByLabelText('카드 제목')).toBeNull();
    // 새 카드 단추에서도 C 표시가 빠진다.
    expect(screen.getByRole('button', { name: '새 카드' })).toBeInTheDocument();
    first.unmount();
    window.history.replaceState(null, '', '/');

    // 다시 열어도 꺼져 있고, ⌘K 창에서 다시 켤 수 있다.
    render(<App />);
    await screen.findByRole('heading', { level: 1, name: /김예준 님/ });
    fireEvent.keyDown(document.body, { key: 'c' });
    await new Promise((r) => setTimeout(r, 20));
    expect(screen.queryByLabelText('카드 제목')).toBeNull();
    fireEvent.keyDown(window, { key: 'k', metaKey: true });
    const dialog = await screen.findByRole('dialog', { name: '빠른 이동' });
    fireEvent.click(within(dialog).getByRole('option', { name: '한 글자 단축키(C) 켜기' }));
    expect(localStorage.getItem('teamai_single_key_shortcuts')).toBeNull();
    fireEvent.keyDown(document.body, { key: 'c' });
    expect(await screen.findByLabelText('카드 제목')).toBeInTheDocument();
  });

  it('⌘K 창에 검색어를 치면 기록을 미리 보이고, Enter로 검색 화면에 간다', async () => {
    render(<App />);
    await screen.findByRole('heading', { level: 1, name: /김예준 님/ });
    fireEvent.keyDown(window, { key: 'k', metaKey: true });
    const dialog = await screen.findByRole('dialog', { name: '빠른 이동' });
    const input = within(dialog).getByRole('combobox');
    fireEvent.change(input, { target: { value: '토큰' } });

    const preview = await within(dialog).findByRole('option', { name: /토큰 재발급 API 추가/ });
    expect(preview.querySelector('mark')?.textContent).toBe('토큰');
    // 맞는 명령이 없으니 맨 위는 '모든 결과 보기'이고 Enter는 검색 화면으로 간다.
    expect(within(dialog).getAllByRole('option')[0]).toHaveTextContent('‘토큰’ 모든 결과 보기');
    fireEvent.keyDown(input, { key: 'Enter' });

    expect(screen.queryByRole('dialog')).toBeNull();
    expect(await screen.findByRole('searchbox', { name: '검색어' })).toHaveValue('토큰');
    expect(within(nav()).getByRole('button', { name: '팀 기록' })).toHaveAttribute('aria-current', 'page');
    expect(within(screen.getByRole('navigation', { name: '팀 기록 메뉴' })).getByRole('button', { name: '검색' })).toHaveAttribute('aria-current', 'page');
    await waitFor(() => expect(window.location.search).toBe('?tab=search&q=%ED%86%A0%ED%81%B0'));

    // 미리 보기 결과를 고르면 그 세션으로 바로 간다.
    fireEvent.keyDown(window, { key: 'k', metaKey: true });
    const again = await screen.findByRole('dialog', { name: '빠른 이동' });
    fireEvent.change(within(again).getByRole('combobox'), { target: { value: '토큰' } });
    fireEvent.click(await within(again).findByRole('option', { name: /토큰 재발급 API 추가/ }));
    expect(await screen.findByRole('heading', { name: '김예준의 세션' })).toBeInTheDocument();
    expect(window.location.search).toBe('?tab=timeline');
  });

  it('?tab=search 링크는 검색 상태 그대로 검색 화면을 연다', async () => {
    window.history.replaceState(null, '', '/?tab=search&q=%ED%86%A0%ED%81%B0&kind=session');
    render(<App />);
    expect(await screen.findByRole('searchbox', { name: '검색어' })).toHaveValue('토큰');
    expect(within(screen.getByRole('group', { name: '종류' })).getByRole('button', { name: 'AI 세션' })).toHaveAttribute('aria-pressed', 'true');
    const results = await screen.findByRole('region', { name: '검색 결과' });
    await within(results).findByText('결과 1개 · 최신순');
    expect(results).toHaveTextContent('토큰 재발급 API 추가');
  });

  it('팀 기록의 파일 칩을 누르면 그 파일로 거른 검색 화면("이 파일의 기록")이 열린다', async () => {
    window.history.replaceState(null, '', '/?tab=timeline');
    render(<App />);
    const chip = await screen.findByRole('button', { name: 'src/auth/TokenService.java 이 파일의 기록' });
    fireEvent.click(chip);
    expect(await screen.findByRole('textbox', { name: '파일' })).toHaveValue('src/auth/TokenService.java');
    await waitFor(() => expect(window.location.search).toBe('?tab=search&file=src%2Fauth%2FTokenService.java'));
  });
});
