import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('team-ai 웹 화면', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('첫 화면에서 기록·공유 안내를 보여주고 새 팀을 만들면 팀 키를 표시한다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/teams') {
        return jsonResponse(
          {
            id: 'team-1',
            name: '캡스톤 1팀',
            createdAt: '2026-11-24T02:00:00Z',
            teamKey: 'tai_t_TESTTEAMKEY12345678901234567890',
          },
          201,
        );
      }
      return jsonResponse({ status: 404, error: 'not found' }, 404);
    });

    render(<App />);

    expect(screen.getByText('무엇이 기록되고 무엇이 공유되나요?')).toBeInTheDocument();
    expect(screen.getByText(/원문은 기본으로 보내지 않습니다/)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: '새 팀 만들기' }));
    fireEvent.change(screen.getByLabelText('팀 이름'), { target: { value: '캡스톤 1팀' } });
    fireEvent.click(screen.getByRole('button', { name: '팀 만들기' }));

    await waitFor(() => {
      expect(screen.getByText('tai_t_TESTTEAMKEY12345678901234567890')).toBeInTheDocument();
    });
  });

  it('접속 방식 탭을 전환하면 팀 이름 입력칸은 비밀번호 입력칸과 다른 새 DOM 요소로 생성된다', () => {
    render(<App />);

    const passwordInput = screen.getByLabelText('팀 키 또는 기록 키');
    expect(passwordInput).toHaveAttribute('type', 'password');

    fireEvent.click(screen.getByRole('tab', { name: '새 팀 만들기' }));

    const teamNameInput = screen.getByLabelText('팀 이름');
    expect(teamNameInput).toHaveAttribute('type', 'text');
    expect(teamNameInput).not.toBe(passwordInput);
  });

  it('팀 키로 접속하면 팀원을 추가하고 기록 키와 .teamai/key 설정 방법을 한 화면에 보여준다', async () => {
    const members: Array<Record<string, unknown>> = [];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const method = init?.method ?? 'GET';
      if (url === '/api/me') {
        return jsonResponse({
          kind: 'TEAM',
          team: { id: 'team-1', name: '캡스톤 1팀', createdAt: '2026-11-24T02:00:00Z' },
          member: null,
        });
      }
      if (url === '/api/teams/team-1/members' && method === 'GET') {
        return jsonResponse(members);
      }
      if (url === '/api/teams/team-1/members' && method === 'POST') {
        const created = {
          id: 'mem-1',
          teamId: 'team-1',
          name: '김민수',
          agent: 'claude-code',
          createdAt: '2026-11-24T02:01:00Z',
          keyPrefix: null,
          keyIssuedAt: null,
        };
        members.push(created);
        return jsonResponse(created, 201);
      }
      if (url === '/api/teams/team-1/members/mem-1/keys' && method === 'POST') {
        members[0] = { ...members[0], keyPrefix: 'tai_m_ABCD', keyIssuedAt: '2026-11-24T02:01:01Z' };
        return jsonResponse(
          {
            memberId: 'mem-1',
            memberName: '김민수',
            key: 'tai_m_MEMBERKEY1234567890123456789012',
            issuedAt: '2026-11-24T02:01:01Z',
          },
          201,
        );
      }
      return jsonResponse([]);
    });

    render(<App />);
    fireEvent.change(screen.getByLabelText('팀 키 또는 기록 키'), {
      target: { value: 'tai_t_TESTTEAMKEY12345678901234567890' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));

    await waitFor(() => {
      expect(screen.getByText('팀원 추가 및 기록 키 발급')).toBeInTheDocument();
    });

    fireEvent.change(screen.getByLabelText('팀원 이름'), { target: { value: '김민수' } });
    fireEvent.click(screen.getByRole('button', { name: '팀원 추가하고 키 발급' }));

    await waitFor(() => {
      expect(screen.getByText('tai_m_MEMBERKEY1234567890123456789012')).toBeInTheDocument();
      expect(screen.getByText('김민수 님이 붙여 넣을 설정 명령')).toBeInTheDocument();
    });
    const origin = window.location.origin;
    const command = `bash .teamai/setup.sh --server '${origin}' --web '${origin}' --key 'tai_m_MEMBERKEY1234567890123456789012'`;
    expect(screen.getByText(command)).toBeInTheDocument();
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    const commandBox = screen.getByText(command).parentElement as HTMLElement;
    fireEvent.click(within(commandBox).getByRole('button', { name: '복사' }));
    await waitFor(() => {
      expect(writeText).toHaveBeenCalledWith(command);
      expect(within(commandBox).getByRole('button', { name: '복사됨' })).toBeInTheDocument();
    });
    await waitFor(() => {
      expect(screen.getByText('무엇이 기록되고 무엇이 공유되나요?')).toBeInTheDocument();
    });
  });

  it('팀 키로 접속하면 팀 키를 다시 발급하고 새 키를 한 번 보여준다', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const method = init?.method ?? 'GET';
      if (url === '/api/me') {
        return jsonResponse({
          kind: 'TEAM',
          team: { id: 'team-1', name: '캡스톤 1팀', createdAt: '2026-11-24T02:00:00Z' },
          member: null,
        });
      }
      if (url === '/api/teams/team-1/team-key' && method === 'POST') {
        return jsonResponse(
          { id: 'team-1', name: '캡스톤 1팀', createdAt: '2026-11-24T02:00:00Z', teamKey: 'tai_t_NEWTEAMKEY123456789012345678' },
          201,
        );
      }
      return jsonResponse([]);
    });
    vi.spyOn(window, 'confirm').mockReturnValue(true);

    render(<App />);
    fireEvent.change(screen.getByLabelText('팀 키 또는 기록 키'), {
      target: { value: 'tai_t_TESTTEAMKEY12345678901234567890' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));
    const button = await screen.findByRole('button', { name: '팀 키 재발급' });
    fireEvent.click(button);

    await waitFor(() => {
      expect(screen.getByText('tai_t_NEWTEAMKEY123456789012345678')).toBeInTheDocument();
    });
    expect(fetchSpy).toHaveBeenCalledWith('/api/teams/team-1/team-key', expect.objectContaining({ method: 'POST' }));
    expect(screen.getByRole('button', { name: '새 팀 키로 화면 전환' })).toBeInTheDocument();
  });

  it('원문 공유를 켠 팀원 세션 상세에서는 다른 팀원에게도 누가 공유한 원문인지 함께 표시한다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') {
        return jsonResponse({
          kind: 'MEMBER',
          team: { id: 'team-1', name: '캡스톤 1팀', createdAt: '2026-11-24T02:00:00Z' },
          member: {
            id: 'mem-2',
            teamId: 'team-1',
            name: '이서준',
            agent: 'claude-code',
            createdAt: '2026-11-24T02:00:00Z',
            keyPrefix: 'tai_m_SEO',
            keyIssuedAt: '2026-11-24T02:00:00Z',
          },
        });
      }
      if (url === '/api/teams/team-1/members') {
        return jsonResponse([
          { id: 'mem-1', teamId: 'team-1', name: '김민수', agent: 'claude-code', createdAt: '2026-11-24T02:00:00Z', keyPrefix: 'tai_m_MIN', keyIssuedAt: '2026-11-24T02:00:00Z' },
          { id: 'mem-2', teamId: 'team-1', name: '이서준', agent: 'claude-code', createdAt: '2026-11-24T02:00:00Z', keyPrefix: 'tai_m_SEO', keyIssuedAt: '2026-11-24T02:00:00Z' },
        ]);
      }
      if (url.startsWith('/api/teams/team-1/sessions')) {
        return jsonResponse([
          {
            id: 'sess-shared-1',
            sessionId: 'shared-sess',
            memberId: 'mem-1',
            memberName: '김민수',
            agent: 'claude-code',
            startedAt: '2026-11-24T02:10:00Z',
            endedAt: null,
            closed: false,
            lastEventAt: '2026-11-24T02:11:00Z',
            promptCount: 1,
            toolCount: 0,
            testsPassed: 0,
            testsFailed: 0,
            lastTestResult: null,
            summary: null,
            summaryAt: null,
            changedFiles: [],
          },
        ]);
      }
      if (url === '/api/sessions/sess-shared-1') {
        return jsonResponse({
          session: {
            id: 'sess-shared-1',
            sessionId: 'shared-sess',
            memberId: 'mem-1',
            memberName: '김민수',
            agent: 'claude-code',
            startedAt: '2026-11-24T02:10:00Z',
            endedAt: null,
            closed: false,
            lastEventAt: '2026-11-24T02:11:00Z',
            promptCount: 1,
            toolCount: 0,
            testsPassed: 0,
            testsFailed: 0,
            lastTestResult: null,
            summary: null,
            summaryAt: null,
            changedFiles: [],
          },
          owner: false,
          files: [],
          testRuns: [],
          events: [
            {
              id: 'ev-shared-1',
              memberId: 'mem-1',
              sessionId: 'shared-sess',
              event: 'UserPromptSubmit',
              agent: 'claude-code',
              occurredAt: '2026-11-24T02:10:05Z',
              receivedAt: '2026-11-24T02:10:06Z',
              toolName: null,
              filePath: null,
              testCommand: null,
              testResult: null,
              detail: null,
              prompt: '팀과 공유하기로 고른 프롬프트입니다.',
            },
          ],
        });
      }
      return jsonResponse([]);
    });

    render(<App />);
    fireEvent.change(screen.getByLabelText('팀 키 또는 기록 키'), {
      target: { value: 'tai_m_SEOJUN_1234567890123456789012345' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));

    await waitFor(() => {
      expect(screen.getByText('김민수 님이 공유한 원문')).toBeInTheDocument();
      expect(screen.getByText('팀과 공유하기로 고른 프롬프트입니다.')).toBeInTheDocument();
    });
  });

  it('원문 공유를 켰지만 아직 프롬프트가 없는 세션에서는 원문 미공유 배너를 표시하지 않는다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') {
        return jsonResponse({
          kind: 'MEMBER',
          team: { id: 'team-1', name: '캡스톤 1팀', createdAt: '2026-11-24T02:00:00Z' },
          member: {
            id: 'mem-1',
            teamId: 'team-1',
            name: '김민수',
            agent: 'claude-code',
            createdAt: '2026-11-24T02:00:00Z',
            keyPrefix: 'tai_m_MIN',
            keyIssuedAt: '2026-11-24T02:00:00Z',
          },
        });
      }
      if (url === '/api/teams/team-1/members') {
        return jsonResponse([
          { id: 'mem-1', teamId: 'team-1', name: '김민수', agent: 'claude-code', createdAt: '2026-11-24T02:00:00Z', keyPrefix: 'tai_m_MIN', keyIssuedAt: '2026-11-24T02:00:00Z' },
        ]);
      }
      if (url.startsWith('/api/teams/team-1/sessions')) {
        return jsonResponse([
          {
            id: 'sess-no-prompt-yet',
            sessionId: 'started-sess',
            memberId: 'mem-1',
            memberName: '김민수',
            agent: 'claude-code',
            startedAt: '2026-11-24T02:30:00Z',
            endedAt: null,
            closed: false,
            lastEventAt: '2026-11-24T02:30:00Z',
            promptCount: 0,
            toolCount: 0,
            testsPassed: 0,
            testsFailed: 0,
            lastTestResult: null,
            summary: null,
            summaryAt: null,
            changedFiles: [],
          },
        ]);
      }
      if (url === '/api/sessions/sess-no-prompt-yet') {
        return jsonResponse({
          session: {
            id: 'sess-no-prompt-yet',
            sessionId: 'started-sess',
            memberId: 'mem-1',
            memberName: '김민수',
            agent: 'claude-code',
            startedAt: '2026-11-24T02:30:00Z',
            endedAt: null,
            closed: false,
            lastEventAt: '2026-11-24T02:30:00Z',
            promptCount: 0,
            toolCount: 0,
            testsPassed: 0,
            testsFailed: 0,
            lastTestResult: null,
            summary: null,
            summaryAt: null,
            changedFiles: [],
          },
          owner: true,
          files: [],
          testRuns: [],
          events: [
            {
              id: 'ev-start-only',
              memberId: 'mem-1',
              sessionId: 'started-sess',
              event: 'SessionStart',
              agent: 'claude-code',
              occurredAt: '2026-11-24T02:30:00Z',
              receivedAt: '2026-11-24T02:30:01Z',
              toolName: null,
              filePath: null,
              testCommand: null,
              testResult: null,
              detail: 'startup',
              prompt: null,
            },
          ],
        });
      }
      return jsonResponse([]);
    });

    render(<App />);
    fireEvent.change(screen.getByLabelText('팀 키 또는 기록 키'), {
      target: { value: 'tai_m_MINSU_12345678901234567890123456' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));

    await waitFor(() => {
      expect(screen.getByText('김민수의 세션')).toBeInTheDocument();
      expect(screen.getByText('세션 시작')).toBeInTheDocument();
    });

    expect(
      screen.queryByText(/원문 공유가 꺼져 있어 이 세션의 원문은 저장되지 않았습니다/),
    ).not.toBeInTheDocument();
  });

  it('기록 키로 접속 시 원문 공유가 꺼진 세션에는 안내 문구를, 기록 연결 확인에서는 최근 이벤트를 보여준다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/me') {
        return jsonResponse({
          kind: 'MEMBER',
          team: { id: 'team-1', name: '캡스톤 1팀', createdAt: '2026-11-24T02:00:00Z' },
          member: {
            id: 'mem-2',
            teamId: 'team-1',
            name: '이서준',
            agent: 'claude-code',
            createdAt: '2026-11-24T02:00:00Z',
            keyPrefix: 'tai_m_SEOX',
            keyIssuedAt: '2026-11-24T02:00:00Z',
          },
        });
      }
      if (url === '/api/teams/team-1/members') {
        return jsonResponse([
          { id: 'mem-1', teamId: 'team-1', name: '김민수', agent: 'claude-code', createdAt: '2026-11-24T02:00:00Z', keyPrefix: 'tai_m_MIN', keyIssuedAt: '2026-11-24T02:00:00Z' },
          { id: 'mem-2', teamId: 'team-1', name: '이서준', agent: 'claude-code', createdAt: '2026-11-24T02:00:00Z', keyPrefix: 'tai_m_SEO', keyIssuedAt: '2026-11-24T02:00:00Z' },
        ]);
      }
      if (url.startsWith('/api/teams/team-1/sessions')) {
        return jsonResponse([
          {
            id: 'sess-pk-1',
            sessionId: 'claude-sess-1',
            memberId: 'mem-1',
            memberName: '김민수',
            agent: 'claude-code',
            startedAt: '2026-11-24T02:10:00Z',
            endedAt: '2026-11-24T02:15:00Z',
            closed: true,
            lastEventAt: '2026-11-24T02:15:00Z',
            promptCount: 1,
            toolCount: 2,
            testsPassed: 1,
            testsFailed: 0,
            lastTestResult: 'passed',
            summary: '로그인 API 응답 형식을 정리하고 테스트를 통과시켰습니다.',
            summaryAt: '2026-11-24T02:15:10Z',
            changedFiles: ['server/src/main/java/dev/teamai/team/TeamService.java'],
          },
        ]);
      }
      if (url === '/api/sessions/sess-pk-1') {
        return jsonResponse({
          session: {
            id: 'sess-pk-1',
            sessionId: 'claude-sess-1',
            memberId: 'mem-1',
            memberName: '김민수',
            agent: 'claude-code',
            startedAt: '2026-11-24T02:10:00Z',
            endedAt: '2026-11-24T02:15:00Z',
            closed: true,
            lastEventAt: '2026-11-24T02:15:00Z',
            promptCount: 1,
            toolCount: 2,
            testsPassed: 1,
            testsFailed: 0,
            lastTestResult: 'passed',
            summary: '로그인 API 응답 형식을 정리하고 테스트를 통과시켰습니다.',
            summaryAt: '2026-11-24T02:15:10Z',
            changedFiles: ['server/src/main/java/dev/teamai/team/TeamService.java'],
          },
          owner: false,
          files: [
            {
              path: 'server/src/main/java/dev/teamai/team/TeamService.java',
              changeCount: 1,
              lastChangedAt: '2026-11-24T02:12:00Z',
            },
          ],
          testRuns: [
            {
              command: './gradlew test',
              result: 'passed',
              occurredAt: '2026-11-24T02:14:00Z',
            },
          ],
          events: [
            {
              id: 'ev-1',
              memberId: 'mem-1',
              sessionId: 'claude-sess-1',
              event: 'UserPromptSubmit',
              agent: 'claude-code',
              occurredAt: '2026-11-24T02:10:05Z',
              receivedAt: '2026-11-24T02:10:06Z',
              toolName: null,
              filePath: null,
              testCommand: null,
              testResult: null,
              detail: null,
              prompt: null,
            },
          ],
        });
      }
      if (url.startsWith('/v1/events/recent')) {
        return jsonResponse([
          {
            id: 'ev-my-1',
            memberId: 'mem-2',
            sessionId: 'my-sess-9',
            event: 'PostToolUse',
            agent: 'claude-code',
            occurredAt: '2026-11-24T02:20:00Z',
            receivedAt: '2026-11-24T02:20:01Z',
            toolName: 'Edit',
            filePath: 'web/src/App.tsx',
            testCommand: null,
            testResult: null,
            detail: null,
            prompt: null,
          },
        ]);
      }
      return jsonResponse([]);
    });

    render(<App />);
    fireEvent.change(screen.getByLabelText('팀 키 또는 기록 키'), {
      target: { value: 'tai_m_MEMBERKEY_SEOJUN_12345678901234' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));

    await waitFor(() => {
      expect(screen.getByText('김민수의 세션')).toBeInTheDocument();
      expect(screen.getByText(/원문 공유가 꺼져 있어 이 세션의 원문은 저장되지 않았습니다/)).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: '기록 연결 확인' }));

    await waitFor(() => {
      expect(screen.getByText(/최근 이벤트 1건이 수신되었습니다/)).toBeInTheDocument();
      expect(screen.getByText('web/src/App.tsx')).toBeInTheDocument();
    });
  });
});
