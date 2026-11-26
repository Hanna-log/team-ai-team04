import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { App } from '../App';
import type { SessionItem, WorkCard } from '../types';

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
const seojun = { ...member, id: 'm-2', name: '서준' };

function item(over: Partial<SessionItem>): SessionItem {
  return {
    id: 'x',
    sessionId: 'x',
    memberId: 'm-1',
    memberName: '지민',
    agent: 'claude-code',
    startedAt: '2026-11-25T09:00:00Z',
    endedAt: null,
    closed: true,
    lastEventAt: '2026-11-25T09:00:00Z',
    promptCount: 0,
    toolCount: 0,
    testsPassed: 0,
    testsFailed: 0,
    lastTestResult: null,
    summary: null,
    summaryAt: null,
    changedFiles: [],
    ...over,
  };
}

const humanItem = item({
  id: 'h-1',
  sessionId: 'git-commit-a1b2c3d',
  memberId: 'm-2',
  memberName: '서준',
  agent: 'human',
  lastEventAt: '2026-11-25T09:30:00Z',
  summary: '로그인 버튼 색 고침',
  changedFiles: ['web/Login.tsx', 'web/Button.tsx'],
  cardId: 'card-1',
  commit: { hash: 'a1b2c3d', message: '로그인 버튼 색 고침', branch: 'card-1-login' },
});

const card: WorkCard = {
  id: 'card-1',
  teamId: 'team-1',
  number: 1,
  title: '로그인 화면',
  description: null,
  status: 'IN_PROGRESS',
  assignee: { memberId: 'm-2', name: '서준', agent: 'claude-code', session: null },
  dueDate: null,
  fileScope: ['web/**'],
  sessions: [
    {
      id: 'h-1',
      sessionId: 'git-commit-a1b2c3d',
      memberName: '서준',
      agent: 'human',
      active: false,
      summary: '로그인 버튼 색 고침',
      lastEventAt: '2026-11-25T09:30:00Z',
      changedFileCount: 2,
      commit: { hash: 'a1b2c3d', message: '로그인 버튼 색 고침', branch: 'card-1-login' },
    },
  ],
  createdAt: '',
  updatedAt: '',
};

function mockServer() {
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = String(input);
    if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
    if (url === '/api/teams/team-1/members') return json([member, seojun]);
    if (url === '/api/teams/team-1/cards') return json([card]);
    if (url.startsWith('/api/teams/team-1/sessions')) {
      return json([
        humanItem,
        item({ id: 'ai-1', sessionId: 'claude-1', summary: 'AI가 API를 고침', lastEventAt: '2026-11-25T09:00:00Z' }),
      ]);
    }
    if (url === '/api/sessions/ai-1') {
      return json({ session: item({ id: 'ai-1', sessionId: 'claude-1' }), owner: true, files: [], testRuns: [], events: [] });
    }
    return json({ error: 'not found' }, 404);
  });
  localStorage.setItem('teamai_access_key', 'tai_m_TEST');
}

describe('직접 작업', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    localStorage.clear();
  });

  it('팀 기록에 AI 세션 사이로 직접 작업 줄이 보이고 펼치면 파일 목록이 보인다', async () => {
    mockServer();
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '팀 기록' }));

    const row = await screen.findByRole('article', { name: '서준 직접 작업' });
    expect(within(row).getByText('직접 작업')).toBeInTheDocument();
    expect(within(row).getByText('로그인 버튼 색 고침')).toBeInTheDocument();
    expect(within(row).getByText('card-1-login')).toBeInTheDocument();
    expect(within(row).getByText('바뀐 파일 2개')).toBeInTheDocument();
    expect(await within(row).findByText('카드: 로그인 화면')).toBeInTheDocument();
    expect(within(row).queryByRole('list', { name: '바뀐 파일' })).toBeNull();

    fireEvent.click(within(row).getByRole('button', { name: '파일 보기' }));
    const files = within(row).getByRole('list', { name: '바뀐 파일' });
    expect(within(files).getByText('web/Login.tsx')).toBeInTheDocument();
    expect(within(files).getByText('web/Button.tsx')).toBeInTheDocument();

    // AI 세션 줄도 함께 보이고, 처음 선택은 AI 세션이다.
    expect(screen.getByText('AI가 API를 고침')).toBeInTheDocument();
  });

  it('카드 화면의 연결된 세션에 직접 작업 커밋이 보이고 AI 세션 상태로 세지 않는다', async () => {
    mockServer();
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));

    const board = await screen.findByRole('article', { name: '로그인 화면' });
    const list = within(board).getByRole('list', { name: '연결된 세션' });
    const commit = within(list).getByRole('listitem', { name: '서준 직접 작업' });
    expect(within(commit).getByText('직접 작업')).toBeInTheDocument();
    expect(within(commit).getByText(/로그인 버튼 색 고침/)).toBeInTheDocument();
    expect(within(commit).getByText(/바뀐 파일 2개/)).toBeInTheDocument();
    expect(within(board).getByText(/연결된 AI 세션 없음/)).toBeInTheDocument();
  });
});
