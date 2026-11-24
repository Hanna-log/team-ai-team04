import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { App } from '../App';
import type { WorkCard } from '../types';

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const member = {
  id: 'm-1',
  teamId: 'team-1',
  name: '지민',
  agent: 'claude-code',
  createdAt: '2026-11-24T00:00:00Z',
  keyPrefix: 'tai_m_ab',
  keyIssuedAt: '2026-11-24T00:00:00Z',
};

describe('계획판', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    localStorage.clear();
  });

  it('카드를 만들고 진행 중으로 옮기면 담당자의 AI 세션이 보이고 다시 열어도 유지된다', async () => {
    let cards: WorkCard[] = [];
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const method = init?.method ?? 'GET';
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/cards' && method === 'GET') return json(cards);
      if (url === '/api/teams/team-1/cards' && method === 'POST') {
        const body = JSON.parse(String(init?.body));
        const card: WorkCard = {
          id: 'c-1',
          teamId: 'team-1',
          title: body.title,
          status: 'TODO',
          assignee: body.assigneeId ? { memberId: 'm-1', name: '지민', agent: 'claude-code', session: null } : null,
          dueDate: body.dueDate,
          fileScope: body.fileScope,
          createdAt: '',
          updatedAt: '',
        };
        cards = [card];
        return json(card, 201);
      }
      if (url === '/api/cards/c-1/status') {
        const { status } = JSON.parse(String(init?.body));
        cards = [
          {
            ...cards[0],
            status,
            assignee: {
              ...cards[0].assignee!,
              session: { id: 's-1', sessionId: 'sess-1', active: true, lastEventAt: '' },
            },
          },
        ];
        return json(cards[0]);
      }
      return json({ error: 'not found' }, 404);
    });

    localStorage.setItem('teamai_access_key', 'tai_m_TEST');
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));

    fireEvent.change(await screen.findByLabelText('카드 제목'), { target: { value: '로그인 API 고치기' } });
    fireEvent.change(screen.getByLabelText('담당자'), { target: { value: 'm-1' } });
    fireEvent.change(screen.getByLabelText('마감일'), { target: { value: '2026-12-01' } });
    fireEvent.change(screen.getByLabelText('건드릴 파일 범위'), { target: { value: 'auth/**\nweb/src/**' } });
    fireEvent.click(screen.getByRole('button', { name: '카드 만들기' }));

    const todo = screen.getByRole('region', { name: '할 일' });
    const card = await within(todo).findByRole('article', { name: '로그인 API 고치기' });
    expect(within(card).getByText('auth/**')).toBeInTheDocument();
    expect(within(card).getByText('2026-12-01')).toBeInTheDocument();
    const createCall = fetchMock.mock.calls.find(([u, i]) => String(u).endsWith('/cards') && i?.method === 'POST');
    expect(JSON.parse(String(createCall?.[1]?.body)).fileScope).toEqual(['auth/**', 'web/src/**']);

    fireEvent.click(within(card).getByRole('button', { name: /진행 중/ }));
    const inProgress = screen.getByRole('region', { name: '진행 중' });
    const moved = await within(inProgress).findByRole('article', { name: '로그인 API 고치기' });
    expect(within(moved).getByText('지민')).toBeInTheDocument();
    expect(within(moved).getByText(/AI 세션 진행 중/)).toBeInTheDocument();

    // 다른 화면에 갔다 돌아와도 서버 상태를 다시 읽어 진행 중에 남는다.
    fireEvent.click(screen.getByRole('button', { name: '팀 기록' }));
    fireEvent.click(screen.getByRole('button', { name: '계획판' }));
    expect(
      await within(await screen.findByRole('region', { name: '진행 중' })).findByRole('article', {
        name: '로그인 API 고치기',
      }),
    ).toBeInTheDocument();
  });
});
