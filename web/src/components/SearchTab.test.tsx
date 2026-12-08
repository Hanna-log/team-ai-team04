import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { chooseOption, optionNames, selectedText } from '../test/select';
import { SearchTab } from './SearchTab';
import { EMPTY_SEARCH, type SearchHit, type SearchState } from '../search';
import type { MeResponse, MemberInfo } from '../types';

const me: MeResponse = {
  kind: 'MEMBER',
  team: { id: 'team-1', name: '검색팀', createdAt: '2026-11-24T00:00:00Z' },
  member: { id: 'm1', teamId: 'team-1', name: '김예준', agent: 'claude-code' },
} as MeResponse;

const members = [
  { id: 'm1', teamId: 'team-1', name: '김예준', agent: 'claude-code' },
  { id: 'm2', teamId: 'team-1', name: '서준', agent: 'codex', removedAt: '2026-11-30T00:00:00Z' },
] as MemberInfo[];

function hit(over: Partial<SearchHit>): SearchHit {
  return {
    kind: 'session',
    id: 'h1',
    at: '2026-12-01T01:00:00Z',
    memberId: 'm1',
    memberName: '김예준',
    memberLeft: false,
    actor: null,
    title: '토큰 재발급 API 추가',
    field: 'decisions',
    snippet: '리프레시 토큰은 httpOnly 쿠키에 둔다',
    highlights: [{ start: 18, end: 20 }],
    files: ['src/auth/TokenService.java'],
    fileCount: 3,
    target: { sessionPk: 'pk-1', cardId: null, cardNumber: 4, commitHash: null, prNumber: null, prUrl: null },
    ...over,
  };
}

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function renderTab(initial: SearchState = EMPTY_SEARCH, handlers = { onOpenSession: vi.fn(), onOpenCard: vi.fn() }) {
  render(<SearchTab me={me} accessKey="" members={members} initial={initial} {...handlers} />);
  return handlers;
}

describe('기록 검색 화면', () => {
  let fetchMock: ReturnType<typeof vi.spyOn>;
  let responses: (url: string) => unknown;

  beforeEach(() => {
    window.history.replaceState(null, '', '/');
    responses = () => ({ items: [], nextCursor: null });
    fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => json(responses(String(input))));
  });
  afterEach(() => {
    vi.restoreAllMocks();
    window.history.replaceState(null, '', '/');
  });

  function lastUrl(): URL {
    const calls = fetchMock.mock.calls;
    return new URL(String(calls[calls.length - 1][0]), 'http://x');
  }

  it('처음에는 예시 검색 3개를 보이고, 누르면 그 검색을 하고 주소에 담는다', async () => {
    renderTab();
    const examples = screen.getByRole('list', { name: '예시 검색' });
    expect(within(examples).getAllByRole('button')).toHaveLength(3);
    expect(fetchMock).not.toHaveBeenCalled();

    fireEvent.click(within(examples).getByRole('button', { name: /README\.md/ }));
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    expect(lastUrl().pathname).toBe('/api/teams/team-1/search');
    expect(lastUrl().searchParams.get('file')).toBe('README.md');
    expect(window.location.search).toBe('?tab=search&file=README.md');
    expect(screen.getByRole('textbox', { name: '파일' })).toHaveValue('README.md');
  });

  it('결과는 종류 태그·사람·시간·일치 부분 강조를 보이고, 나간 팀원을 표시한다', async () => {
    responses = () => ({
      items: [
        hit({}),
        hit({ id: 'h2', kind: 'commit', memberId: 'm2', memberName: '서준', memberLeft: true, title: '로그인 화면 문구 수정', field: 'message', snippet: '로그인 화면 문구 수정', highlights: [{ start: 0, end: 3 }], files: [], fileCount: 0, target: { sessionPk: 'pk-2', cardId: null, cardNumber: null, commitHash: 'a1b2c3d', prNumber: null, prUrl: null } }),
        hit({ id: 'h3', kind: 'review', memberId: null, memberName: null, actor: 'seoyeon', title: '로그인 토큰 재발급', field: 'review', snippet: '재발급 실패 테스트도', highlights: [{ start: 0, end: 3 }], files: [], fileCount: 0, target: { sessionPk: null, cardId: 'c1', cardNumber: 4, commitHash: null, prNumber: 7, prUrl: null } }),
      ],
      nextCursor: null,
    });
    renderTab({ ...EMPTY_SEARCH, q: '쿠키' });
    const results = await screen.findByRole('region', { name: '검색 결과' });
    await within(results).findByText('토큰 재발급 API 추가');
    expect(lastUrl().searchParams.get('q')).toBe('쿠키');

    const marks = results.querySelectorAll('mark');
    expect(Array.from(marks).map((m) => m.textContent)).toEqual(['쿠키', '로그인', '재발급']);
    expect(within(results).getByText('결정과 이유')).toBeInTheDocument();
    expect(within(results).getByText('AI 세션')).toBeInTheDocument();
    expect(within(results).getByText('직접 작업')).toBeInTheDocument();
    expect(within(results).getByText('a1b2c3d')).toBeInTheDocument();
    expect(within(results).getByText('나간 팀원')).toBeInTheDocument();
    expect(within(results).getByText('seoyeon')).toBeInTheDocument();
    expect(within(results).getByText('PR #7')).toBeInTheDocument();
    expect(within(results).getByText('+2개')).toBeInTheDocument();
  });

  it('파일·사람·종류·기간 필터를 바꾸면 그 조건으로 다시 찾고 주소에 담는다', async () => {
    renderTab({ ...EMPTY_SEARCH, q: '토큰' });
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());

    fireEvent.change(screen.getByRole('textbox', { name: '파일' }), { target: { value: 'src/auth/**' } });
    // 사람 후보는 지금 팀원만(ui/02 나간 팀원 규칙)
    expect(await optionNames(screen.getByRole('combobox', { name: '사람' }))).not.toContain('서준 (나간 팀원)');
    await chooseOption(screen.getByRole('combobox', { name: '사람' }), '김예준');
    fireEvent.click(within(screen.getByRole('group', { name: '종류' })).getByRole('button', { name: '카드 대화' }));
    fireEvent.click(within(screen.getByRole('group', { name: '종류' })).getByRole('button', { name: '인수인계' }));
    fireEvent.change(screen.getByLabelText('부터'), { target: { value: '2026-11-24' } });
    fireEvent.change(screen.getByLabelText('까지'), { target: { value: '2026-12-01' } });

    await waitFor(() => expect(lastUrl().searchParams.get('to')).toBe('2026-12-01'));
    const params = lastUrl().searchParams;
    expect(params.get('q')).toBe('토큰');
    expect(params.get('file')).toBe('src/auth/**');
    expect(params.get('member')).toBe('m1');
    expect(params.get('kind')).toBe('comment,handoff');
    expect(params.get('from')).toBe('2026-11-24');
    expect(within(screen.getByRole('group', { name: '종류' })).getByRole('button', { name: '카드 대화' })).toHaveAttribute('aria-pressed', 'true');
    expect(new URLSearchParams(window.location.search).get('kind')).toBe('comment,handoff');
    expect(new URLSearchParams(window.location.search).get('tab')).toBe('search');

    fireEvent.click(screen.getByRole('button', { name: '거르기 풀기' }));
    await waitFor(() => expect(window.location.search).toBe('?tab=search&q=%ED%86%A0%ED%81%B0'));
  });

  it('나간 팀원은 사람 후보에 없지만, 링크로 골라져 왔으면 표시와 함께 남는다', async () => {
    renderTab({ ...EMPTY_SEARCH, member: 'm2' });
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    expect(lastUrl().searchParams.get('member')).toBe('m2');
    expect(selectedText(screen.getByRole('combobox', { name: '사람' }))).toBe('서준 (나간 팀원)');
    expect(await optionNames(screen.getByRole('combobox', { name: '사람' }))).toContain('서준 (나간 팀원)');
  });

  it('맞는 기록이 없으면 빈 결과 안내를 보인다', async () => {
    renderTab({ ...EMPTY_SEARCH, q: '없는말' });
    expect(await screen.findByText(/맞는 기록이 없어요/)).toBeInTheDocument();
  });

  it('↑↓로 결과를 옮기고 Enter(누르기)로 세션·카드를 연다', async () => {
    responses = () => ({
      items: [hit({}), hit({ id: 'h2', kind: 'card', title: '로그인 토큰 재발급', field: 'title', snippet: '로그인 토큰 재발급', highlights: [], files: [], fileCount: 0, target: { sessionPk: null, cardId: 'c1', cardNumber: 4, commitHash: null, prNumber: null, prUrl: null } })],
      nextCursor: null,
    });
    const handlers = renderTab({ ...EMPTY_SEARCH, q: '토큰' });
    const results = await screen.findByRole('region', { name: '검색 결과' });
    await within(results).findByText('토큰 재발급 API 추가');
    const input = screen.getByRole('searchbox', { name: '검색어' });
    const rows = results.querySelectorAll<HTMLButtonElement>('[data-result]');

    fireEvent.keyDown(input, { key: 'ArrowDown' });
    expect(rows[0]).toHaveFocus();
    fireEvent.keyDown(rows[0], { key: 'ArrowDown' });
    expect(rows[1]).toHaveFocus();
    fireEvent.keyDown(rows[1], { key: 'ArrowUp' });
    expect(rows[0]).toHaveFocus();
    fireEvent.keyDown(rows[0], { key: 'ArrowUp' });
    expect(input).toHaveFocus();

    fireEvent.click(rows[0]);
    expect(handlers.onOpenSession).toHaveBeenCalledWith('pk-1');
    fireEvent.click(rows[1]);
    expect(handlers.onOpenCard).toHaveBeenCalledWith(4);
  });

  it('다음 쪽이 있으면 더 보기로 커서를 붙여 이어 받는다', async () => {
    responses = (url) =>
      url.includes('cursor=c2')
        ? { items: [hit({ id: 'h9', title: '둘째 쪽 기록' })], nextCursor: null }
        : { items: [hit({})], nextCursor: 'c2' };
    renderTab({ ...EMPTY_SEARCH, q: '토큰' });
    fireEvent.click(await screen.findByRole('button', { name: '더 보기' }));
    expect(await screen.findByText('둘째 쪽 기록')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '더 보기' })).toBeNull();
  });
});
