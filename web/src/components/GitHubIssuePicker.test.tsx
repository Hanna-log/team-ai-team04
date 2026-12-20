import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GitHubIssuePicker } from './GitHubIssuePicker';
import { chooseOption } from '../test/select';
import type { GitHubIssue, MemberInfo, WorkCard } from '../types';

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const issue = (n: number, assignees: string[] = []): GitHubIssue => ({
  repositoryId: 501, id: n + 5000, number: n, title: `이슈 ${n}`, state: 'open', assignees,
  url: `https://github.com/example/project/issues/${n}`, updatedAt: '2026-10-01T00:00:00Z',
});

const card = (n: number): WorkCard => ({
  id: `c-${n}`, number: n, teamId: 'team-1', title: `이슈 ${n}`, description: null, status: 'TODO', assignee: null,
  dueDate: null, fileScope: [], sessions: [], createdAt: '', updatedAt: '', githubIssue: issue(n),
} as WorkCard);

const members = [
  { id: 'm-1', teamId: 'team-1', name: '이승현', agent: 'claude-code', createdAt: '', keyPrefix: null, keyIssuedAt: null, githubLogin: 'Hanna-log' },
  { id: 'm-2', teamId: 'team-1', name: '박지민', agent: 'codex', createdAt: '', keyPrefix: null, keyIssuedAt: null, githubLogin: null },
] as MemberInfo[];

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('GitHub 이슈 가져오기', () => {
  it('열린 이슈 전체를 10개씩 쪽으로 보여 주고, 고른 이슈만 한꺼번에 가져온다(카드 있는 이슈는 못 고름)', async () => {
    const all = Array.from({ length: 23 }, (_, i) => issue(i + 1));
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.endsWith('/github')) return json({ repository: 'example/project', newIssueUrl: null, ready: true });
      if (url.endsWith('/github/issues/search')) return json(all);
      if (url.endsWith('/github/issues/import')) return json({ created: 2, existing: 0 });
      return json([]);
    });
    const onImported = vi.fn();
    render(<GitHubIssuePicker teamId="team-1" accessKey="k" cards={[card(1)]} onConnected={vi.fn()} onImported={onImported}
      members={members} />);
    fireEvent.click(screen.getByRole('button', { name: 'GitHub 이슈 가져오기' }));
    fireEvent.click(await screen.findByRole('button', { name: '검색' }));

    expect(await screen.findByText('열린 이슈 23개')).toBeTruthy();
    expect(screen.getByText(/이슈 10$/)).toBeTruthy();
    expect(screen.queryByText(/이슈 11$/)).toBeNull();
    expect((screen.getByRole('checkbox', { name: /^#1 이슈 1 ·/ }) as HTMLInputElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('checkbox', { name: /^#2 이슈 2 ·/ }));

    const pages = screen.getByRole('navigation', { name: '열린 이슈 쪽' });
    fireEvent.click(within(pages).getByRole('button', { name: '3' }));
    expect(screen.getByText(/이슈 23$/)).toBeTruthy();
    fireEvent.click(screen.getByRole('checkbox', { name: /^#23 이슈 23 ·/ }));
    fireEvent.click(screen.getByRole('button', { name: '고른 이슈 2개 카드로 가져오기' }));

    await waitFor(() => expect(onImported).toHaveBeenCalled());
    const call = fetchMock.mock.calls.find(([url]) => String(url).endsWith('/github/issues/import'));
    expect(JSON.parse(String(call?.[1]?.body))).toEqual({ scope: 'selected', numbers: [2, 23] });
    expect(await screen.findByText(/고른 이슈 2개를 새 카드로 가져왔습니다/)).toBeTruthy();
  });

  it('담당자를 골라 그 사람의 이슈만 가져오고, 시작 안 한 카드만 가져오기를 취소한다', async () => {
    const people = [members[0], { ...members[1], githubLogin: 'jimin' }];
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.endsWith('/github')) return json({ repository: 'example/project', newIssueUrl: null, ready: true });
      if (url.endsWith('/search')) return json([issue(1, ['hanna-log']), issue(2, ['jimin']), issue(3, ['Hanna-log', 'jimin']), issue(4)]);
      if (url.endsWith('/import')) return json({ created: 1, existing: 0 });
      if (url.endsWith('/cancel-import')) return json({ hidden: 1 });
      return json([]);
    });
    const mine = { ...card(1), githubIssue: issue(1, ['Hanna-log']) } as WorkCard;
    const started = { ...card(5), status: 'IN_PROGRESS', githubIssue: issue(5, ['Hanna-log']) } as WorkCard;
    render(<GitHubIssuePicker teamId="team-1" accessKey="k" cards={[mine, started, card(6)]} onConnected={vi.fn()}
      members={people} myMemberId="m-1" />);
    fireEvent.click(screen.getByRole('button', { name: 'GitHub 이슈 가져오기' }));
    const body = (path: string) =>
      JSON.parse(String(fetchMock.mock.calls.find(([url]) => String(url).endsWith(path))?.[1]?.body));

    // 개인 키로 들어오면 처음부터 내가 골라져 있고, 공통 이슈(3)는 빠진다.
    fireEvent.click(await screen.findByRole('button', { name: '이슈 가져오기' }));
    expect(await screen.findByText(/이승현 \(나\) 이슈 1개를 카드로 가져왔습니다/)).toBeTruthy();
    expect(body('/import')).toEqual({ scope: 'selected', numbers: [1] });

    fireEvent.click(screen.getByRole('button', { name: '시작 안 한 1개 가져오기 취소' }));
    expect(await screen.findByText(/이슈 1개를 계획판에서 뺐습니다/)).toBeTruthy();
    expect(body('/cancel-import')).toEqual({ cardIds: ['c-1'] });

    await chooseOption(screen.getByRole('combobox', { name: '담당자별로 가져오기' }), '모든 담당자');
    expect(screen.getByRole('button', { name: '시작 안 한 2개 가져오기 취소' })).toBeTruthy();
  });

  it('담당자 없는 이슈 카드를 여러 장 골라 GitHub 아이디가 있는 팀원으로 한꺼번에 지정한다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.endsWith('/github')) return json({ repository: 'example/project', newIssueUrl: null, ready: true });
      if (url.endsWith('/github/issues/assignees')) return json([card(3), card(4)]);
      return json([]);
    });
    const onAssigned = vi.fn();
    render(<GitHubIssuePicker teamId="team-1" accessKey="k" cards={[card(3), card(4), card(5)]} onConnected={vi.fn()}
      members={members} onAssigned={onAssigned} />);
    fireEvent.click(screen.getByRole('button', { name: 'GitHub 이슈 가져오기' }));

    expect(await screen.findByText(/담당자 없는 이슈 카드 3장/)).toBeTruthy();
    fireEvent.click(screen.getByRole('checkbox', { name: '#3 이슈 3' }));
    fireEvent.click(screen.getByRole('checkbox', { name: '#4 이슈 4' }));
    await chooseOption(screen.getByRole('combobox', { name: '담당자' }), '이승현 (Hanna-log)');
    fireEvent.click(screen.getByRole('button', { name: '고른 2장 담당자 지정' }));

    await waitFor(() => expect(onAssigned).toHaveBeenCalled());
    const call = fetchMock.mock.calls.find(([url]) => String(url).endsWith('/github/issues/assignees'));
    expect(JSON.parse(String(call?.[1]?.body))).toEqual({ cardIds: ['c-3', 'c-4'], memberId: 'm-1' });
    expect(await screen.findByText(/담당자를 이승현\(으\)로 바꿨습니다/)).toBeTruthy();
  });
});
