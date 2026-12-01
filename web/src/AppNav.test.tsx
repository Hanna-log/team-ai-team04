import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';
import { ThemeProvider } from './theme';

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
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
    const opener = screen.getByRole('button', { name: /^화면 이동·새 카드/ });
    opener.focus();
    fireEvent.keyDown(window, { key: 'k', metaKey: true });
    const dialog = await screen.findByRole('dialog', { name: '빠른 이동' });
    const input = within(dialog).getByRole('combobox', { name: '이동할 곳' });
    expect(input).toHaveFocus();
    expect(within(dialog).getByText(/기록 검색\(파일·사람·기간\)은 다음 작업에서/)).toBeInTheDocument();
    for (const label of ['오늘', '계획판', '팀 기록', '공용 규칙', '자료실', '설정', '새 카드']) {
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
    const quick = screen.getByRole('button', { name: /^화면 이동·새 카드 (⌘K|Ctrl K)$/ });
    expect(quick.textContent).toContain('화면 이동·새 카드');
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
});
