import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { chooseOption, optionDisabled, selectedText } from '../test/select';
import { App } from '../App';
import { PlanBoardTab, branchName, issueBranchName } from './PlanBoardTab';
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

describe('issueBranchName', () => {
  it('GitHub 이슈 카드는 팀 규칙대로 {타입}/{이슈 번호}-{키워드}', () => {
    expect(issueBranchName(94, '[Chore] : ‼️test → 메인 모플 레포로 옮길 때 할 일 정리‼️')).toBe('chore/94-test');
    expect(issueBranchName(165, '[Feat] : Create API 만들기')).toBe('feat/165-create-api');
    expect(issueBranchName(7, '로그인 고치기')).toBe('feat/7-work');
    expect(issueBranchName(8, '[Meeting] 회의')).toBe('feat/8-work');
  });
});

describe('branchName', () => {
  it('제목의 영문·숫자로 짧은 설명을 만들고 없으면 work를 쓴다', () => {
    expect(branchName(12, 'Login API 고치기')).toBe('card-12-login-api');
    expect(branchName(7, '로그인 고치기')).toBe('card-7-work');
  });
});

describe('계획판', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    localStorage.clear();
  });

  it('내가 만든 카드만 고치기·지우기 단추가 있고, 지우면 한 번 더 묻고, 확인하면 DELETE를 보내 계획판에서 뺀다. 내 세션 요약만 고치기 단추가 보인다', async () => {
    const session = (id: string, memberId: string, memberName: string) => ({
      id, sessionId: id, memberId, memberName, agent: 'claude-code', active: false, summary: '요약',
      lastEventAt: '2026-12-09T00:00:00Z',
      structured: { headline: `${memberName} 요약`, status: 'done', done: [], decisions: [], headsUp: [], remaining: [] },
    });
    const card: WorkCard = {
      id: 'c-9', number: 9, teamId: 'team-1', title: '잘못 만든 카드', description: null,
      status: 'TODO', assignee: null, dueDate: null, fileScope: [],
      sessions: [session('s-mine', 'm-1', '지민'), session('s-other', 'm-2', '서준')], createdAt: '', updatedAt: '',
      createdBy: 'm-1',
    } as unknown as WorkCard;
    // 남(서준)이 만든 카드에는 지우기 단추가 없다.
    const others = { ...card, id: 'c-10', number: 10, title: '서준이 만든 카드', sessions: [], createdBy: 'm-2' } as WorkCard;
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/cards') return json([card, others]);
      if (url === '/api/cards/c-9' && init?.method === 'DELETE') return new Response(null, { status: 204 });
      return json([]);
    });

    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));
    const article = await screen.findByRole('article', { name: '잘못 만든 카드' });
    expect(within(article).getAllByRole('button', { name: /요약 고치기/ })).toHaveLength(1);
    const othersArticle = screen.getByRole('article', { name: '서준이 만든 카드' });
    expect(within(othersArticle).queryByRole('button', { name: /카드 지우기/ })).toBeNull();
    expect(within(othersArticle).queryByRole('button', { name: '카드 고치기' })).toBeNull();

    fireEvent.click(within(article).getByRole('button', { name: /카드 지우기/ }));
    const confirm = within(article).getByRole('group', { name: '카드 지우기 확인' });
    expect(within(confirm).getByText(/AI 세션 기록은 남고/)).toBeTruthy();
    fireEvent.click(within(confirm).getByRole('button', { name: '지우기 확인' }));

    await waitFor(() => expect(screen.queryByRole('article', { name: '잘못 만든 카드' })).toBeNull());
    expect(fetchMock.mock.calls.some(([u, i]) => String(u) === '/api/cards/c-9' && i?.method === 'DELETE')).toBe(true);
  });

  it('내가 만든 카드의 제목·설명을 고치면 PATCH를 보내고 고친 값을 보여 준다', async () => {
    const card = {
      id: 'c-3', number: 3, teamId: 'team-1', title: '옛 제목', description: '옛 설명',
      status: 'TODO', assignee: null, dueDate: null, fileScope: [], sessions: [], createdAt: '', updatedAt: '',
      createdBy: 'm-1',
    } as WorkCard;
    let sent: unknown = null;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/cards') return json([card]);
      if (url === '/api/cards/c-3' && init?.method === 'PATCH') {
        sent = JSON.parse(String(init.body));
        return json({ ...card, title: '새 제목', description: null });
      }
      return json([]);
    });

    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));
    const article = await screen.findByRole('article', { name: '옛 제목' });
    fireEvent.click(within(article).getByRole('button', { name: '카드 고치기' }));
    const form = within(article).getByRole('form', { name: '카드 고치기' });
    expect((within(form).getByLabelText('설명') as HTMLTextAreaElement).value).toBe('옛 설명');
    fireEvent.change(within(form).getByLabelText('카드 제목'), { target: { value: ' 새 제목 ' } });
    fireEvent.change(within(form).getByLabelText('설명'), { target: { value: '  ' } });
    fireEvent.click(within(form).getByRole('button', { name: '저장' }));

    expect(await screen.findByRole('article', { name: '새 제목' })).toBeTruthy();
    expect(sent).toEqual({ title: '새 제목', description: null });
    expect(screen.queryByText('옛 설명')).toBeNull();
  });

  it('GitHub 이슈 URL로 찾은 열린 이슈를 기존 카드에 연결하고 연결을 해제한다', async () => {
    const local: WorkCard = {
      id: 'c-1', number: 17, teamId: 'team-1', title: '로컬 작업', description: '보존할 댓글과 작업 맥락',
      status: 'TODO', assignee: null, dueDate: null, fileScope: [], sessions: [], createdAt: '', updatedAt: '',
    };
    const issue = {
      repositoryId: 501, id: 91, number: 12, title: 'GitHub 작업', state: 'open', assignees: ['octocat'],
      url: 'https://github.com/example/project/issues/12', updatedAt: '2026-10-01T00:00:00Z',
    };
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/cards') return json([local]);
      if (url === '/api/teams/team-1/github') {
        return json({ repository: 'example/project', newIssueUrl: 'https://github.com/example/project/issues/new', ready: true });
      }
      if (url.endsWith('/github/issues/search')) return json([issue]);
      if (url.endsWith('/github/branches')) return json({ 12: ['feat/playlist-12-login'] });
      if (url.endsWith('/github/issues')) return json({ ...local, title: issue.title, githubIssue: issue });
      if (url.endsWith('/github/refresh')) return json({ error: 'GitHub 접근이 거부되었습니다.' }, 502);
      if (url === '/api/cards/c-1/github') return json(local);
      return json([]);
    });

    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));
    expect((await screen.findByRole('link', { name: 'GitHub에서 새 이슈 만들기' })).getAttribute('href'))
      .toBe('https://github.com/example/project/issues/new');
    fireEvent.change(screen.getByLabelText(/이슈 제목 검색 또는 GitHub 이슈 URL/), { target: { value: issue.url } });
    fireEvent.click(screen.getByRole('button', { name: '검색' }));
    await chooseOption(await screen.findByRole('combobox', { name: '연결할 작업 카드' }), new RegExp(local.title));
    fireEvent.click(screen.getByRole('button', { name: '기존 카드에 연결' }));

    const linked = await screen.findByRole('article', { name: 'GitHub 작업' });
    // 팀원과 이어지지 않은 GitHub 담당자는 담당자 칸에 GitHub 아이디로 보인다.
    expect(within(linked).getByRole('combobox', { name: 'GitHub 작업 담당자' }).textContent).toContain('GitHub: octocat');
    expect(within(linked).getByText('보존할 댓글과 작업 맥락')).toBeTruthy();
    // 브랜치 이름 복사는 저장소에 실제로 있는 그 이슈의 브랜치(도메인 포함)를 쓴다.
    expect(await within(linked).findByText('feat/playlist-12-login')).toBeTruthy();
    const connect = fetchMock.mock.calls.find(([url]) => String(url).endsWith('/github/issues'));
    expect(JSON.parse(String(connect?.[1]?.body))).toEqual({ repositoryId: 501, id: 91, number: 12, cardId: 'c-1' });

    fireEvent.click(within(linked).getByRole('button', { name: '이슈 새로고침' }));
    expect(await screen.findByText('GitHub 접근이 거부되었습니다.')).toBeTruthy();
    fireEvent.click(within(linked).getByRole('button', { name: '연결 해제' }));
    fireEvent.click(within(linked).getByRole('button', { name: '연결 해제 확인' }));
    expect(within(await screen.findByRole('article', { name: '로컬 작업' })).getByRole('combobox')).toBeTruthy();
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
          description: body.description ?? null,
          status: 'TODO',
          assignee: body.assigneeId ? { memberId: 'm-1', name: '지민', agent: 'claude-code', session: null } : null,
          dueDate: body.dueDate,
          fileScope: body.fileScope,
          sessions: [],
          createdAt: '',
          updatedAt: '',
        };
        cards = [card];
        return json(card, 201);
      }
      if (url === '/api/cards/c-1/status') {
        const { status } = JSON.parse(String(init?.body));
        const linked = {
          id: 's-1',
          sessionId: 'sess-1',
          memberName: '지민',
          agent: 'claude-code',
          active: true,
          summary: null,
          lastEventAt: '2026-11-25T08:30:00Z',
        };
        cards = [
          {
            ...cards[0],
            status,
            assignee: {
              ...cards[0].assignee!,
              session: linked,
            },
            sessions: [linked],
          },
        ];
        return json(cards[0]);
      }
      if (url.startsWith('/api/teams/team-1/sessions')) return json([]);
      return json({ error: 'not found' }, 404);
    });

    localStorage.setItem('teamai_access_key', 'tai_m_TEST');
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));

    fireEvent.change(await screen.findByLabelText('카드 제목'), { target: { value: '로그인 API 고치기' } });
    fireEvent.change(screen.getByLabelText('설명'), { target: { value: '만료된 토큰은 401로 응답한다.' } });
    await chooseOption(screen.getByRole('combobox', { name: '담당자' }), /^지민/);
    fireEvent.change(screen.getByLabelText('마감일'), { target: { value: '2026-12-01' } });
    fireEvent.change(screen.getByLabelText('건드릴 파일 범위'), { target: { value: 'auth/**\nweb/src/**' } });
    fireEvent.click(screen.getByRole('button', { name: '카드 만들기' }));

    const todo = screen.getByRole('region', { name: '할 일' });
    const card = await within(todo).findByRole('article', { name: '로그인 API 고치기' });
    expect(within(card).getByText('만료된 토큰은 401로 응답한다.')).toBeInTheDocument();
    expect(within(card).getByText('auth/**')).toBeInTheDocument();
    expect(within(card).getByText('2026-12-01')).toBeInTheDocument();
    const createCall = fetchMock.mock.calls.find(([u, i]) => String(u).endsWith('/cards') && i?.method === 'POST');
    const createBody = JSON.parse(String(createCall?.[1]?.body));
    expect(createBody.description).toBe('만료된 토큰은 401로 응답한다.');
    expect(createBody.fileScope).toEqual(['auth/**', 'web/src/**']);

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

  it('세션 시작 명령을 복사하고 연결된 세션을 누르면 팀 기록의 해당 세션 상세로 이동한다', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    });

    const cardWithSessions: WorkCard = {
      id: 'card-uuid-42',
      teamId: 'team-1',
      number: 12,
      title: '카드로 세션 시작',
      description: '훅이 카드 문맥을 읽고 세션을 연결한다.',
      status: 'IN_PROGRESS',
      assignee: {
        memberId: 'm-1',
        name: '지민',
        agent: 'claude-code',
        session: {
          id: 'sess-pk-2',
          sessionId: 'claude-sess-2',
          memberName: '지민',
          agent: 'claude-code',
          active: false,
          summary: '카드 단건 조회 API와 훅 문맥 주입을 구현함',
          lastEventAt: '2026-11-25T09:00:00Z',
        },
      },
      dueDate: '2026-12-05',
      fileScope: ['.teamai/hooks/**', 'web/src/**'],
      sessions: [
        {
          id: 'sess-pk-2',
          sessionId: 'claude-sess-2',
          memberName: '지민',
          agent: 'claude-code',
          active: false,
          summary: '카드 단건 조회 API와 훅 문맥 주입을 구현함',
          lastEventAt: '2026-11-25T09:00:00Z',
        },
      ],
      createdAt: '',
      updatedAt: '',
    };

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/cards') return json([cardWithSessions]);
      if (url.startsWith('/api/teams/team-1/sessions')) {
        return json([
          {
            id: 'sess-pk-other',
            sessionId: 'claude-sess-other',
            memberId: 'm-1',
            memberName: '지민',
            agent: 'claude-code',
            startedAt: '2026-11-25T09:10:00Z',
            endedAt: null,
            closed: false,
            lastEventAt: '2026-11-25T09:10:00Z',
            promptCount: 1,
            toolCount: 0,
            testsPassed: 0,
            testsFailed: 0,
            lastTestResult: null,
            summary: '다른 일반 세션',
            summaryAt: '2026-11-25T09:10:00Z',
            changedFiles: [],
          },
          {
            id: 'sess-pk-2',
            sessionId: 'claude-sess-2',
            memberId: 'm-1',
            memberName: '지민',
            agent: 'claude-code',
            startedAt: '2026-11-25T08:50:00Z',
            endedAt: '2026-11-25T09:00:00Z',
            closed: true,
            lastEventAt: '2026-11-25T09:00:00Z',
            promptCount: 3,
            toolCount: 5,
            testsPassed: 2,
            testsFailed: 0,
            lastTestResult: 'passed',
            summary: '카드 단건 조회 API와 훅 문맥 주입을 구현함',
            summaryAt: '2026-11-25T09:00:00Z',
            changedFiles: ['web/src/components/PlanBoardTab.tsx'],
          },
        ]);
      }
      if (url === '/api/sessions/sess-pk-2') {
        return json({
          session: {
            id: 'sess-pk-2',
            sessionId: 'claude-sess-2',
            memberId: 'm-1',
            memberName: '지민',
            agent: 'claude-code',
            startedAt: '2026-11-25T08:50:00Z',
            endedAt: '2026-11-25T09:00:00Z',
            closed: true,
            lastEventAt: '2026-11-25T09:00:00Z',
            promptCount: 3,
            toolCount: 5,
            testsPassed: 2,
            testsFailed: 0,
            lastTestResult: 'passed',
            summary: '카드 단건 조회 API와 훅 문맥 주입을 구현함',
            summaryAt: '2026-11-25T09:00:00Z',
            changedFiles: ['web/src/components/PlanBoardTab.tsx'],
          },
          owner: true,
          files: [{ path: 'web/src/components/PlanBoardTab.tsx', changeCount: 1, lastChangedAt: '2026-11-25T09:00:00Z' }],
          testRuns: [],
          events: [],
        });
      }
      if (url === '/api/sessions/sess-pk-other') {
        return json({
          session: {
            id: 'sess-pk-other',
            sessionId: 'claude-sess-other',
            memberId: 'm-1',
            memberName: '지민',
            agent: 'claude-code',
            startedAt: '2026-11-25T09:10:00Z',
            endedAt: null,
            closed: false,
            lastEventAt: '2026-11-25T09:10:00Z',
            promptCount: 1,
            toolCount: 0,
            testsPassed: 0,
            testsFailed: 0,
            lastTestResult: null,
            summary: '다른 일반 세션',
            summaryAt: '2026-11-25T09:10:00Z',
            changedFiles: [],
          },
          owner: true,
          files: [],
          testRuns: [],
          events: [],
        });
      }
      return json({ error: 'not found' }, 404);
    });

    localStorage.setItem('teamai_access_key', 'tai_m_TEST');
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));

    const card = await screen.findByRole('article', { name: '카드로 세션 시작' });
    expect(within(card).getByText('bash .teamai/run.sh --card card-uuid-42')).toBeInTheDocument();
    expect(within(card).getByText(/AI 세션 끝남/)).toBeInTheDocument();

    fireEvent.click(within(card).getByRole('button', { name: '이 카드로 세션 시작' }));
    await waitFor(() => {
      expect(writeText).toHaveBeenCalledWith('bash .teamai/run.sh --card card-uuid-42');
    });
    expect(await within(card).findByRole('button', { name: '복사됨' })).toBeInTheDocument();

    // 카드 번호와 PR을 잇는 브랜치 이름 복사
    expect(within(card).getByText('#12')).toBeInTheDocument();
    expect(within(card).getByText('card-12-work')).toBeInTheDocument();
    fireEvent.click(within(card).getByRole('button', { name: '브랜치 이름 복사' }));
    await waitFor(() => {
      expect(writeText).toHaveBeenCalledWith('card-12-work');
    });

    const sessionList = within(card).getByRole('list', { name: '연결된 세션' });
    expect(within(sessionList).getByText('종료됨')).toBeInTheDocument();
    expect(within(sessionList).getByText('카드 단건 조회 API와 훅 문맥 주입을 구현함')).toBeInTheDocument();
    fireEvent.click(within(sessionList).getAllByRole('button', { name: /세션 열기/ })[0]);

    const detailRegion = await screen.findByRole('region', { name: '세션 상세' });
    await waitFor(() => {
      expect(within(detailRegion).getByText(/세션 ID: claude-sess-2/)).toBeInTheDocument();
    });
    expect(within(detailRegion).getByText('카드 단건 조회 API와 훅 문맥 주입을 구현함')).toBeInTheDocument();
  });

  it('겹친 두 카드에 겹침 표시와 기록(언제, 누구와, 어떤 파일)이 보인다', async () => {
    const base = {
      teamId: 'team-1',
      description: null,
      status: 'IN_PROGRESS' as const,
      dueDate: null,
      sessions: [],
      createdAt: '',
      updatedAt: '',
    };
    const cards: WorkCard[] = [
      {
        ...base,
        id: 'card-a',
        title: 'JWT 로그인 마무리',
        assignee: { memberId: 'm-1', name: '지민', agent: 'claude-code', session: null },
        fileScope: ['auth/**'],
        overlaps: [
          {
            detectedAt: '2026-11-25T09:30:00Z',
            withMemberId: 'm-2',
            withMemberName: '서준',
            withCardId: 'card-b',
            withCardTitle: 'SecurityConfig 정리',
            files: ['config/SecurityConfig.java'],
          },
        ],
      },
      {
        ...base,
        id: 'card-b',
        title: 'SecurityConfig 정리',
        assignee: { memberId: 'm-2', name: '서준', agent: 'codex', session: null },
        fileScope: ['config/**'],
        overlaps: [
          {
            detectedAt: '2026-11-25T09:30:00Z',
            withMemberId: 'm-1',
            withMemberName: '지민',
            withCardId: 'card-a',
            withCardTitle: 'JWT 로그인 마무리',
            files: ['config/SecurityConfig.java'],
          },
        ],
      },
      {
        ...base,
        id: 'card-c',
        title: '문서 다듬기',
        assignee: null,
        status: 'TODO',
        fileScope: [],
        overlaps: [],
      },
    ];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/cards') return json(cards);
      return json([]);
    });

    localStorage.setItem('teamai_access_key', 'tai_m_TEST');
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));

    const inProgress = await screen.findByRole('region', { name: '진행 중' });
    const a = await within(inProgress).findByRole('article', { name: 'JWT 로그인 마무리' });
    const b = within(inProgress).getByRole('article', { name: 'SecurityConfig 정리' });

    expect(within(a).getByText('겹침 · 서준의 SecurityConfig 정리')).toBeInTheDocument();
    expect(within(b).getByText('겹침 · 지민의 JWT 로그인 마무리')).toBeInTheDocument();

    const record = within(a).getByRole('list', { name: '겹침 기록' });
    expect(within(record).getByText('config/SecurityConfig.java')).toBeInTheDocument();
    expect(within(record).getByText(/서준/)).toBeInTheDocument();
    expect(record.querySelector('time[datetime="2026-11-25T09:30:00Z"]')).not.toBeNull();

    const todo = screen.getByRole('region', { name: '할 일' });
    const c = within(todo).getByRole('article', { name: '문서 다듬기' });
    expect(within(c).queryByText(/겹침/)).not.toBeInTheDocument();
  });

  it('상대가 직접 작업 중이면 겹침 표시에 "팀원(직접 작업)"으로 보인다', async () => {
    const cards: WorkCard[] = [
      {
        id: 'card-a',
        teamId: 'team-1',
        title: 'JWT 로그인 마무리',
        description: null,
        status: 'IN_PROGRESS',
        assignee: { memberId: 'm-1', name: '지민', agent: 'claude-code', session: null },
        dueDate: null,
        fileScope: ['auth/**'],
        sessions: [],
        overlaps: [
          {
            detectedAt: '2026-11-25T09:30:00Z',
            withMemberId: 'm-2',
            withMemberName: '서준',
            withCardId: null,
            withCardTitle: null,
            files: ['auth/Login.java'],
            humanWork: true,
          },
        ],
        activities: [],
        createdAt: '',
        updatedAt: '',
      },
    ];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/cards') return json(cards);
      return json([]);
    });

    localStorage.setItem('teamai_access_key', 'tai_m_TEST');
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));

    const inProgress = await screen.findByRole('region', { name: '진행 중' });
    const a = await within(inProgress).findByRole('article', { name: 'JWT 로그인 마무리' });
    expect(within(a).getByText('겹침 · 서준(직접 작업)')).toBeInTheDocument();
    const record = within(a).getByRole('list', { name: '겹침 기록' });
    expect(within(record).getByText(/서준\(직접 작업\)/)).toBeInTheDocument();
    expect(within(record).queryByText(/카드 없는 세션/)).not.toBeInTheDocument();
    expect(within(record).getByText('auth/Login.java')).toBeInTheDocument();
  });

  it('카드에 마지막 아키텍처 검사 결과(통과·실패·시간 초과) 배지가 보인다', async () => {
    const base = {
      teamId: 'team-1',
      description: null,
      status: 'IN_PROGRESS' as const,
      assignee: null,
      dueDate: null,
      fileScope: [],
      sessions: [],
      createdAt: '',
      updatedAt: '',
    };
    const cards: WorkCard[] = [
      { ...base, id: 'c1', title: '통과 카드', archCheck: { result: 'passed', summary: null, durationMs: 4200, checkedAt: '2026-11-25T09:00:00Z' } },
      {
        ...base,
        id: 'c2',
        title: '실패 카드',
        archCheck: {
          result: 'failed',
          summary: '어긴 규칙: modules should be free of cycles; 파일: OrderService.java',
          durationMs: 3000,
          checkedAt: '2026-11-25T09:00:00Z',
        },
      },
      { ...base, id: 'c3', title: '시간 초과 카드', archCheck: { result: 'timeout', summary: '검사가 180초 안에 끝나지 않았어요.', durationMs: 180000, checkedAt: '2026-11-25T09:00:00Z' } },
      { ...base, id: 'c4', title: '검사 없는 카드' },
      {
        ...base,
        id: 'c5',
        title: 'N+1 카드',
        archCheck: { result: 'failed', kind: 'n-plus-one', summary: 'N+1 의심: 쿼리 21번(상한 3번)', durationMs: 2000, checkedAt: '2026-11-25T09:00:00Z' },
      },
    ];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/cards') return json(cards);
      return json([]);
    });

    localStorage.setItem('teamai_access_key', 'tai_m_TEST');
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));

    const inProgress = await screen.findByRole('region', { name: '진행 중' });
    const passed = await within(inProgress).findByRole('article', { name: '통과 카드' });
    expect(within(passed).getByText('아키텍처 검사 통과 · 4초').closest('[data-signal]')).toHaveAttribute('data-signal', 'check-passed');
    const failed = within(inProgress).getByRole('article', { name: '실패 카드' });
    expect(within(failed).getByRole('alert')).toHaveAttribute('data-signal', 'check-failed');
    expect(within(failed).getByText('아키텍처 검사 실패 · 3초')).toBeInTheDocument();
    expect(within(failed).getByText(/OrderService\.java/)).toBeInTheDocument();
    const timeout = within(inProgress).getByRole('article', { name: '시간 초과 카드' });
    expect(within(timeout).getByText('아키텍처 검사 시간 초과 · 180초')).toBeInTheDocument();
    const none = within(inProgress).getByRole('article', { name: '검사 없는 카드' });
    expect(within(none).queryByText(/아키텍처 검사/)).not.toBeInTheDocument();
    const nPlusOne = within(inProgress).getByRole('article', { name: 'N+1 카드' });
    expect(within(nPlusOne).getByRole('alert')).toHaveAttribute('data-signal', 'n-plus-one');
    expect(within(nPlusOne).getByText('N+1 의심 · 쿼리 수 검사 실패 · 2초')).toBeInTheDocument();
    expect(within(nPlusOne).getByText(/쿼리 21번\(상한 3번\)/)).toBeInTheDocument();
  });

  it('겹침 경고 뒤 계속한 기록이 카드 활동 기록에 보인다', async () => {
    const cards: WorkCard[] = [
      {
        id: 'card-a',
        teamId: 'team-1',
        title: 'JWT 로그인 마무리',
        description: null,
        status: 'IN_PROGRESS',
        assignee: { memberId: 'm-2', name: '서준', agent: 'claude-code', session: null },
        dueDate: null,
        fileScope: ['auth/**'],
        sessions: [],
        activities: [
          {
            occurredAt: '2026-11-25T10:05:00Z',
            kind: 'OVERLAP_CONTINUED',
            memberId: 'm-1',
            memberName: '지민',
            withCardId: 'card-b',
            withCardTitle: '계획판 화면',
            withMemberName: '지민',
            filePath: 'auth/Login.java',
          },
        ],
        createdAt: '',
        updatedAt: '',
      },
    ];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/cards') return json(cards);
      return json([]);
    });

    localStorage.setItem('teamai_access_key', 'tai_m_TEST');
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));

    const card = await screen.findByRole('article', { name: 'JWT 로그인 마무리' });
    const log = within(card).getByRole('region', { name: '활동 기록' });
    expect(within(log).getByText(/지민 · 겹침 경고 뒤 계속 고침 \(상대: 지민의 계획판 화면\)/)).toBeInTheDocument();
    expect(within(log).getByText('auth/Login.java')).toBeInTheDocument();
    expect(log.querySelector('time[datetime="2026-11-25T10:05:00Z"]')).not.toBeNull();
  });

  it('이어받은 카드에서 인수인계를 펼치면 이전 담당자 요약·바뀐 파일·남은 일이 보인다', async () => {
    const cards: WorkCard[] = [
      {
        id: 'card-h',
        teamId: 'team-1',
        title: '로그인 API 고치기',
        description: '만료 토큰 재발급 경로 남음',
        status: 'IN_PROGRESS',
        assignee: { memberId: 'm-1', name: '지민', agent: 'claude-code', session: null },
        dueDate: null,
        fileScope: [],
        sessions: [],
        handoff: {
          remaining: '만료 토큰 재발급 경로 남음',
          sessions: [
            {
              sessionId: 's-1',
              memberName: '서준',
              summary: '401 처리 추가, 재발급은 아직',
              lastEventAt: '2026-11-24T09:00:00Z',
              changedFiles: ['auth/Login.java'],
            },
          ],
          changedFiles: ['auth/Login.java'],
          truncatedFiles: 0,
          overlaps: [],
          activities: [],
        },
        createdAt: '',
        updatedAt: '',
      },
      {
        id: 'card-n',
        teamId: 'team-1',
        title: '새 카드',
        description: null,
        status: 'TODO',
        assignee: null,
        dueDate: null,
        fileScope: [],
        sessions: [],
        handoff: null,
        createdAt: '',
        updatedAt: '',
      },
    ];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/cards') return json(cards);
      return json([]);
    });

    localStorage.setItem('teamai_access_key', 'tai_m_TEST');
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));

    const card = await screen.findByRole('article', { name: '로그인 API 고치기' });
    const toggle = within(card).getByRole('button', { name: /인수인계 · 이전 세션 1개/ });
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    expect(within(card).queryByRole('region', { name: '인수인계' })).toBeNull();
    fireEvent.click(toggle);
    const panel = within(card).getByRole('region', { name: '인수인계' });
    expect(within(panel).getByText('401 처리 추가, 재발급은 아직')).toBeInTheDocument();
    expect(within(panel).getByText('auth/Login.java')).toBeInTheDocument();
    expect(within(panel).getByText('만료 토큰 재발급 경로 남음')).toBeInTheDocument();

    const plain = screen.getByRole('article', { name: '새 카드' });
    expect(within(plain).queryByRole('button', { name: /인수인계/ })).toBeNull();
  });

  it('카드의 담당자 선택 상자로 담당자를 바꾸면 담당자 변경 API를 부른다', async () => {
    const seojun = { ...member, id: 'm-2', name: '서준' };
    const card: WorkCard = {
      id: 'card-a', teamId: 'team-1', title: '로그인 고치기', description: null, status: 'IN_PROGRESS',
      assignee: { memberId: member.id, name: member.name, agent: 'claude-code', session: null },
      dueDate: null, fileScope: [], sessions: [], createdAt: '', updatedAt: '',
    };
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member, seojun]);
      if (url === '/api/teams/team-1/cards') return json([card]);
      if (url === '/api/cards/card-a/assignee' && init?.method === 'PATCH')
        return json({ ...card, assignee: { memberId: 'm-2', name: '서준', agent: 'claude-code', session: null } });
      return json([]);
    });

    localStorage.setItem('teamai_access_key', 'tai_m_TEST');
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '계획판' }));

    const select = await screen.findByRole('combobox', { name: '로그인 고치기 담당자' });
    expect(await optionDisabled(select, '담당자 없음')).toBe(true);
    await chooseOption(select, '서준');
    await waitFor(() => expect(selectedText(screen.getByRole('combobox', { name: '로그인 고치기 담당자' }))).toBe('서준'));
    const call = fetchMock.mock.calls.find(([u]) => String(u) === '/api/cards/card-a/assignee');
    expect(JSON.parse(String(call?.[1]?.body))).toEqual({ assigneeId: 'm-2' });
  });

  it('홈의 답장으로 계획판을 열면 그 카드(완료 열이어도)로 스크롤하고 강조·포커스한다', async () => {
    const base = { teamId: 'team-1', description: null, assignee: null, dueDate: null, fileScope: [], sessions: [], createdAt: '', updatedAt: '' };
    const cards: WorkCard[] = [
      { ...base, id: 'c1', number: 1, title: '할 일 카드', status: 'TODO' },
      { ...base, id: 'c15', number: 15, title: '댓글 목록 API', status: 'DONE' },
    ];
    const home = {
      viewer: { kind: 'MEMBER', memberId: member.id, memberName: member.name },
      memberCount: 1, workingCount: 0, people: [], overlaps: [], myCards: [], records: [],
      inbox: [{ kind: 'MENTION', key: 'mention:1', at: '2026-11-24T01:00:00Z', fromName: '서준',
        card: { id: 'c15', number: 15, title: '댓글 목록 API' }, text: '확인 부탁해요', versionId: null,
        versionNo: 0, suspicious: false, remainingCount: 0 }],
    };
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') return json({ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member });
      if (url === '/api/teams/team-1/members') return json([member]);
      if (url === '/api/teams/team-1/home') return json(home);
      if (url === '/api/teams/team-1/cards') return json(cards);
      if (url.startsWith('/api/cards/') && url.endsWith('/thread')) return json({ cardId: 'c15', cardNumber: 15, items: [] });
      return json([]);
    });
    const scrolled: Element[] = [];
    Element.prototype.scrollIntoView = vi.fn(function (this: Element) {
      scrolled.push(this);
    });

    localStorage.setItem('teamai_access_key', 'tai_m_TEST');
    render(<App />);
    const inbox = await screen.findByRole('region', { name: /나에게 온 것/ });
    fireEvent.click(within(inbox).getByRole('button', { name: '답장' }));

    const target = await screen.findByRole('article', { name: '댓글 목록 API' });
    await waitFor(() => expect(scrolled).toContain(target));
    expect(target).toHaveAttribute('aria-current', 'true');
    expect(target).toHaveFocus();
    expect(within(target).getByText('선택한 카드')).toBeInTheDocument();
    expect(screen.getByRole('article', { name: '할 일 카드' })).not.toHaveAttribute('aria-current');
    // jsdom에는 scrollIntoView가 없다: 이 시험에서만 붙였던 것을 뗀다.
    Reflect.deleteProperty(Element.prototype, 'scrollIntoView');
  });

  it('기록 없는 할 일 이슈와 완료 카드는 제목만 보이고 누르면 펼쳐진다', async () => {
    const base = { teamId: 'team-1', description: null, assignee: null, dueDate: null, fileScope: [], sessions: [], createdAt: '', updatedAt: '' };
    const githubIssue = { number: 7, title: '대기 이슈', url: 'https://github.com/a/b/issues/7', state: 'open', assignees: [] } as unknown as WorkCard['githubIssue'];
    const cards: WorkCard[] = [
      { ...base, id: 'manual', number: 1, title: '직접 만든 카드', status: 'TODO' },
      { ...base, id: 'idle', number: 2, title: '대기 이슈', status: 'TODO', githubIssue },
      ...Array.from({ length: 7 }, (_, i): WorkCard => ({
        ...base, id: `d${i}`, number: 10 + i, title: `완료 ${i}`, status: 'DONE', updatedAt: `2026-12-1${i}T00:00:00Z`,
      })),
    ];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) =>
      json(String(input) === '/api/teams/team-1/cards' ? cards : []));
    render(<PlanBoardTab me={{ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member } as never} accessKey="" members={[member]} />);

    expect(await screen.findByRole('article', { name: '직접 만든 카드' })).toBeInTheDocument();
    expect(screen.queryByRole('article', { name: '대기 이슈' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /대기 이슈/ }));
    expect(screen.getByRole('article', { name: '대기 이슈' })).toBeInTheDocument();

    const done = screen.getByRole('region', { name: '완료' });
    expect(within(done).queryByRole('article')).not.toBeInTheDocument();
    expect(within(done).getByRole('button', { name: /완료 6/ })).toBeInTheDocument();
    expect(within(done).getAllByRole('button')).toHaveLength(7);
    expect(within(done).getByRole('region', { name: '완료 · 미배정' })).toBeInTheDocument();
    fireEvent.click(within(done).getByRole('button', { name: /완료 1/ }));
    expect(within(done).getByRole('article', { name: '완료 1' })).toBeInTheDocument();
  });

  it('팀원 모두가 담당인 이슈는 공통으로 보이고, 공통을 고르면 everyone으로 보낸다', async () => {
    const base = { teamId: 'team-1', description: null, assignee: null, dueDate: null, fileScope: [], createdAt: '', updatedAt: '', status: 'TODO' as const };
    const people = [{ ...member, id: 'm-1', name: '이승현', githubLogin: 'Hanna' }, { ...member, id: 'm-2', name: '김수영', githubLogin: 'suyoung' }];
    const issue = (number: number, assignees: string[]) => ({
      repositoryId: 501, id: number, number, title: `이슈 ${number}`, state: 'open', assignees, url: `https://github.com/a/b/issues/${number}`, updatedAt: '',
    }) as unknown as WorkCard['githubIssue'];
    const cards: WorkCard[] = [
      { ...base, id: 'all', number: 1, title: '이슈 7', sessions: [], githubIssue: issue(7, ['hanna', 'suyoung']) },
      { ...base, id: 'one', number: 2, title: '이슈 8', sessions: [], githubIssue: issue(8, []) },
    ];
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/teams/team-1/cards') return json(cards);
      if (url.endsWith('/github/issues/assignees')) return json([{ ...cards[1], githubIssue: issue(8, ['hanna', 'suyoung']) }]);
      return json([]);
    });
    render(<PlanBoardTab me={{ kind: 'TEAM', team: { id: 'team-1', name: '1팀', createdAt: '' }, member: null } as never} accessKey="" members={people} />);

    fireEvent.click(await screen.findByRole('button', { name: /이슈 7/ }));
    expect(screen.getByRole('combobox', { name: '이슈 7 담당자' })).toHaveTextContent('공통 (팀원 모두)');
    fireEvent.click(screen.getByRole('button', { name: /이슈 8/ }));
    const select = screen.getByRole('combobox', { name: '이슈 8 담당자' });
    expect(select).toHaveTextContent('담당자 없음');
    await chooseOption(select, '공통 (팀원 모두)');
    await waitFor(() => expect(screen.getByRole('combobox', { name: '이슈 8 담당자' })).toHaveTextContent('공통 (팀원 모두)'));
    const call = fetchMock.mock.calls.find(([url]) => String(url).endsWith('/github/issues/assignees'))!;
    expect(JSON.parse(String(call[1]?.body))).toEqual({ cardIds: ['one'], everyone: true });
  });

  it('제목·번호로 찾고 담당자별로 보며, 최신 이슈를 바로 가져온다', async () => {
    const base = { teamId: 'team-1', description: null, assignee: null, dueDate: null, fileScope: [], sessions: [], createdAt: '', updatedAt: '', status: 'TODO' as const };
    const people = [{ ...member, id: 'm-1', name: '이승현', githubLogin: 'Hanna' }, { ...member, id: 'm-2', name: '김수영', githubLogin: 'suyoung' }];
    const card = (n: number, title: string, assignees: string[]): WorkCard => ({
      ...base, id: `c${n}`, number: n, title,
      githubIssue: { repositoryId: 501, id: n, number: 300 + n, title, state: 'open', assignees, url: 'https://github.com/a/b', updatedAt: '' } as unknown as WorkCard['githubIssue'],
    });
    let cards = [card(1, '로그인 API', ['Hanna']), card(2, '알림 목록', ['suyoung']), card(3, 'README 마감', ['Hanna', 'suyoung']), card(4, '빈 이슈', [])];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.endsWith('/github/issues/sync')) {
        cards = [...cards, card(5, '새로 생긴 이슈', [])];
        return json({ added: 1, updated: 0, removed: 0 });
      }
      return json(url === '/api/teams/team-1/cards' ? cards : []);
    });
    render(<PlanBoardTab me={{ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member: people[0] } as never} accessKey="" members={people} />);
    const titles = () => within(screen.getByRole('region', { name: '할 일' })).queryAllByRole('button').map((b) => b.textContent);
    await screen.findByRole('button', { name: /로그인 API/ });

    // 팀원 → 공통 → 미배정으로 나뉘어 제목이 처음부터 모두 보인다.
    expect(screen.getAllByRole('region', { name: /^할 일 · / }).map((r) => r.getAttribute('aria-label')))
      .toEqual(['이승현', '김수영', '공통', '미배정'].map((name) => `할 일 · ${name}`));
    expect(titles()).toEqual(['#1로그인 API', '#2알림 목록', '#3README 마감', '#4빈 이슈']);

    fireEvent.change(screen.getByRole('searchbox', { name: '카드 검색' }), { target: { value: '#302' } });
    expect(titles()).toEqual(['#2알림 목록']);
    fireEvent.change(screen.getByRole('searchbox', { name: '카드 검색' }), { target: { value: 'readme' } });
    expect(titles()).toEqual(['#3README 마감']);
    fireEvent.click(screen.getByRole('button', { name: '모두 보기' }));

    const who = screen.getByRole('combobox', { name: '담당자별 보기' });
    await chooseOption(who, '내 담당');
    expect(titles()).toEqual(['#1로그인 API']);
    await chooseOption(who, '공통');
    expect(titles()).toEqual(['#3README 마감']);
    await chooseOption(who, '담당자 없음');
    expect(titles()).toEqual(['#4빈 이슈']);

    fireEvent.click(screen.getByRole('button', { name: '최신 이슈 가져오기' }));
    expect(await screen.findByText('새 카드 1개, 바뀐 카드 0개, 지운 카드 0개를 반영했어요.')).toBeInTheDocument();
    expect(titles()).toEqual(['#4빈 이슈', '#5새로 생긴 이슈']);
  });

  it('개인 키면 네 칸 모두 내 이슈가 맨 위에 오고, 팀 키면 팀원 순서 그대로다', async () => {
    const base = { teamId: 'team-1', description: null, assignee: null, dueDate: null, fileScope: [], sessions: [], createdAt: '', updatedAt: '' };
    const people = [{ ...member, id: 'm-1', name: '김수영', githubLogin: 'suyoung' }, { ...member, id: 'm-2', name: '이승현', githubLogin: 'Hanna' }];
    const statuses = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE'] as const;
    const cards: WorkCard[] = statuses.flatMap((status, s) => ['suyoung', 'Hanna'].map((login, i) => {
      const n = s * 10 + i + 1;
      return { ...base, id: `c${n}`, number: n, title: `${login} 이슈 ${n}`, status,
        githubIssue: { repositoryId: 501, id: n, number: n, title: '', state: status === 'DONE' ? 'closed' : 'open', assignees: [login], url: 'https://github.com/a/b', updatedAt: '' } as unknown as WorkCard['githubIssue'] };
    }));
    cards.push({ ...base, id: 'manual', number: 99, title: '수영이 만든 카드', status: 'TODO', assignee: { memberId: 'm-1', name: '김수영' } } as WorkCard);
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => json(String(input) === '/api/teams/team-1/cards' ? cards : []));
    const first = () => ['할 일', '진행 중', '리뷰 중', '완료'].map((name) =>
      within(screen.getByRole('region', { name })).getAllByText(/이슈 \d+$/)[0].textContent);

    const team = { id: 'team-1', name: '1팀', createdAt: '' };
    const view = render(<PlanBoardTab me={{ kind: 'MEMBER', team, member: people[1] } as never} accessKey="" members={people} />);
    await screen.findByText('Hanna 이슈 2');
    expect(first()).toEqual(['Hanna 이슈 2', 'Hanna 이슈 12', 'Hanna 이슈 22', 'Hanna 이슈 32'].map((t) => expect.stringContaining(t)));
    // 다른 팀원이 직접 만든 카드도 내 이슈보다 아래에 온다.
    const mine = screen.getByText('Hanna 이슈 2');
    expect(mine.compareDocumentPosition(screen.getByRole('article', { name: '수영이 만든 카드' }))).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
    view.unmount();

    render(<PlanBoardTab me={{ kind: 'TEAM', team, member: null } as never} accessKey="" members={people} />);
    await screen.findByText('Hanna 이슈 2');
    expect(first()).toEqual(['suyoung 이슈 1', 'suyoung 이슈 11', 'suyoung 이슈 21', 'suyoung 이슈 31'].map((t) => expect.stringContaining(t)));
  });

  it('내 카드가 없어도 할 일과 완료 맨 위에 내 이름이 보이고, 찾는 중에는 숨는다', async () => {
    const people = [{ ...member, id: 'm-1', name: '김수영', githubLogin: 'suyoung' }, { ...member, id: 'm-2', name: '이승현', githubLogin: 'Hanna' }];
    const cards = [{
      id: 'c1', teamId: 'team-1', number: 1, title: '수영 이슈', description: null, status: 'TODO', assignee: null, dueDate: null, fileScope: [], sessions: [], createdAt: '', updatedAt: '',
      githubIssue: { repositoryId: 501, id: 1, number: 1, title: '', state: 'open', assignees: ['suyoung'], url: 'https://github.com/a/b', updatedAt: '' },
    }];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => json(String(input) === '/api/teams/team-1/cards' ? cards : []));
    render(<PlanBoardTab me={{ kind: 'MEMBER', team: { id: 'team-1', name: '1팀', createdAt: '' }, member: people[1] } as never} accessKey="" members={people} />);
    await screen.findByText('수영 이슈');
    const groups = () => screen.queryAllByRole('region', { name: / · / }).map((r) => r.getAttribute('aria-label'));
    expect(groups()).toEqual(['할 일 · 이승현', '할 일 · 김수영', '완료 · 이승현']);
    expect(within(screen.getByRole('region', { name: '할 일 · 이승현' })).getByText('카드 없음')).toBeInTheDocument();

    fireEvent.change(screen.getByRole('searchbox', { name: '카드 검색' }), { target: { value: '수영' } });
    expect(groups()).toEqual(['할 일 · 김수영']);
  });
});
