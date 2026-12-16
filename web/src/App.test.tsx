import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';
import type { RecordStatus } from './types';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

/** 가짜 서버의 세션 쿠키 상태. POST /api/session 뒤에만 쿠키로 들어온 요청이 통과한다. */
let loggedIn = false;
const loginBodies: string[] = [];

async function openStartView() {
  const buttons = await screen.findAllByRole('button', { name: '시작하기' });
  fireEvent.click(buttons[0]);
  return screen.findByLabelText('팀 키 또는 개인 키');
}

function sessionGate(url: string, init?: RequestInit): Response | null {
  const method = init?.method ?? 'GET';
  if (url === '/api/session' && method === 'POST') {
    const key = JSON.parse(String(init?.body)).key as string;
    loginBodies.push(key);
    if (!key.startsWith('tai_')) return jsonResponse({ status: 401, error: '키가 올바르지 않습니다.' }, 401);
    loggedIn = true;
    return new Response(null, { status: 204 });
  }
  if (url === '/api/session' && method === 'DELETE') {
    loggedIn = false;
    return new Response(null, { status: 204 });
  }
  if (!loggedIn && url !== '/api/teams') {
    return jsonResponse({ status: 401, error: '키가 필요합니다.' }, 401);
  }
  return null;
}

describe('team-ai 웹 화면', () => {
  beforeEach(() => {
    localStorage.clear();
    loggedIn = false;
    loginBodies.length = 0;
  });

  it('키로 접속하면 세션으로 들어가고 키는 localStorage에도 Authorization에도 남기지 않는다', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
      if (url === '/api/me') {
        return jsonResponse({ kind: 'TEAM', team: { id: 'team-1', name: '캡스톤 1팀', createdAt: '2026-11-24T02:00:00Z' }, member: null });
      }
      return jsonResponse([]);
    });

    render(<App />);
    fireEvent.change(await openStartView(), {
      target: { value: 'tai_t_TESTTEAMKEY12345678901234567890' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));
    await screen.findByText('캡스톤 1팀');

    expect(loginBodies).toEqual(['tai_t_TESTTEAMKEY12345678901234567890']);
    for (let i = 0; i < localStorage.length; i++) {
      expect(localStorage.getItem(localStorage.key(i) as string)).not.toContain('tai_t_');
    }
    for (const [, init] of fetchSpy.mock.calls) {
      expect(new Headers(init?.headers).has('Authorization')).toBe(false);
    }

    // 키 변경(로그아웃)은 DELETE /api/session을 부르고 비로그인 첫 화면으로 돌아간다.
    fireEvent.click(screen.getByRole('button', { name: /키 변경\(로그아웃\)/ }));
    await screen.findAllByRole('button', { name: '시작하기' });
    expect(fetchSpy).toHaveBeenCalledWith('/api/session', expect.objectContaining({ method: 'DELETE' }));
    expect(loggedIn).toBe(false);
  });

  it('개인 키로 시작하기를 다시 열고 Windows에서 AI 없이 첫 기록을 확인한다', async () => {
    loggedIn = true;
    let receipt = 0;
    const member = { id: 'member-1', name: '민수', agent: 'codex' };
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
      if (url === '/api/me') {
        return jsonResponse({ kind: 'MEMBER', team: { id: 'team-1', name: '시작팀' }, member });
      }
      if (url.endsWith('/members')) return jsonResponse([member]);
      if (url.endsWith('/github')) return jsonResponse({ repository: 'team/repo', ready: false });
      if (url.endsWith('/record-status')) {
        receipt++;
        if (receipt === 4) return jsonResponse({ error: 'unavailable' }, 503);
        return jsonResponse([{
          memberId: member.id,
          diagnosticAt: receipt >= 2 ? '2026-11-24T02:00:00Z' : null,
          gitAt: receipt >= 3 ? '2026-11-24T03:00:00Z' : null,
          intellijAt: null,
          aiAt: null,
          unknownAt: null,
        }]);
      }
      return jsonResponse([]);
    });

    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '설정' }));
    fireEvent.click(await screen.findByRole('button', { name: '시작하기' }));
    expect(await screen.findByText('미수신')).toBeVisible();
    expect(await screen.findByRole('link', { name: 'team/repo' })).toHaveAttribute('href', 'https://github.com/team/repo');
    expect(screen.getByText('macOS 터미널에서 실행합니다.')).toBeVisible();
    fireEvent.click(screen.getByLabelText('Windows Git Bash'));
    fireEvent.click(screen.getByLabelText('AI 미사용'));
    expect(screen.getByText(/PowerShell/)).toBeVisible();
    expect(screen.queryByText(/Codex는/)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: '수신 상태 새로고침' }));
    expect(await screen.findByText('진단만 도착')).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: '수신 상태 새로고침' }));
    expect(await screen.findByText('실제 첫 기록 도착')).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: '수신 상태 새로고침' }));
    expect(await screen.findByText(/수신 상태를 확인하지 못했습니다/)).toBeVisible();
    expect(screen.queryByText('미수신')).toBeNull();
    expect(screen.queryByText('실제 첫 기록 도착')).toBeNull();
  });

  it('최근 진단보다 오래된 실제 기록만 있으면 새 기록을 기다린다', async () => {
    loggedIn = true;
    const member = { id: 'member-1', name: '민수', agent: 'codex' };
    const receipt: RecordStatus = {
      memberId: member.id,
      diagnosticAt: null,
      gitAt: '2026-11-24T02:00:00Z',
      intellijAt: '2026-11-24T02:00:00.123Z',
      aiAt: null,
      unknownAt: null,
    };
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
      if (url === '/api/me') {
        return jsonResponse({ kind: 'MEMBER', team: { id: 'team-1', name: '시작팀' }, member });
      }
      if (url.endsWith('/members')) return jsonResponse([member]);
      if (url.endsWith('/record-status')) return jsonResponse([receipt]);
      return jsonResponse([]);
    });

    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '설정' }));
    fireEvent.click(await screen.findByRole('button', { name: '시작하기' }));
    expect(await screen.findByText('실제 첫 기록 도착')).toBeVisible();
    const oldGitReceipt = screen.getByText('Git', { selector: 'dt' }).parentElement?.textContent;

    receipt.diagnosticAt = '2026-11-24T02:00:00.123100Z';
    fireEvent.click(screen.getByRole('button', { name: '수신 상태 새로고침' }));
    expect(await screen.findByText('최근 진단 이후 새 기록을 기다리는 중')).toBeVisible();
    expect(screen.queryByText('실제 첫 기록 도착')).toBeNull();
    expect(screen.getByText('Git', { selector: 'dt' }).parentElement?.textContent).toBe(oldGitReceipt);

    receipt.aiAt = '2026-11-24T02:00:00.123200Z';
    fireEvent.click(screen.getByRole('button', { name: '수신 상태 새로고침' }));
    expect(await screen.findByText('실제 첫 기록 도착')).toBeVisible();
  });

  it('새로고침하면 쿠키로 다시 들어온다', async () => {
    loggedIn = true;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
      if (url === '/api/me') {
        return jsonResponse({ kind: 'TEAM', team: { id: 'team-1', name: '쿠키팀', createdAt: '2026-11-24T02:00:00Z' }, member: null });
      }
      return jsonResponse([]);
    });

    render(<App />);
    await screen.findByText('쿠키팀');
    expect(loginBodies).toEqual([]);
  });

  it('개인 키로도 위 메뉴에서 자료실을 열고, ?tab=help&doc= 링크로 문서를 바로 연다', async () => {
    loggedIn = true;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
      if (url === '/api/me') {
        return jsonResponse({
          kind: 'MEMBER',
          team: { id: 'team-1', name: '도움팀', createdAt: '2026-11-24T02:00:00Z' },
          member: { id: 'm1', name: '서준', agent: 'claude-code' },
        });
      }
      return jsonResponse([]);
    });

    render(<App />);
    await screen.findByText('도움팀');
    fireEvent.click(screen.getByRole('button', { name: '자료실' }));
    // 자료실은 화면별 코드 나누기로 열 때 받는다(ui/02).
    expect(await screen.findByRole('article', { name: 'team-ai 설명서' })).toBeInTheDocument();
    cleanup();

    window.history.replaceState(null, '', '/?tab=help&doc=troubleshooting');
    try {
      render(<App />);
      expect(await screen.findByRole('article', { name: '문제 해결' })).toBeInTheDocument();
    } finally {
      window.history.replaceState(null, '', '/');
    }
  });

  it('로그아웃 요청이 실패하면 오류를 보여주고 다시 시도할 수 있다', async () => {
    loggedIn = true;
    let failLogout = true;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/session' && init?.method === 'DELETE' && failLogout) {
        return jsonResponse({ error: '요청에 실패했습니다.' }, 503);
      }
      const gate = sessionGate(url, init);
      if (gate) return gate;
      if (url === '/api/me') {
        return jsonResponse({ kind: 'TEAM', team: { id: 'team-1', name: '쿠키팀' }, member: null });
      }
      return jsonResponse([]);
    });

    render(<App />);
    const logout = await screen.findByRole('button', { name: '키 변경(로그아웃)' });
    fireEvent.click(logout);
    expect(await screen.findByText(/로그아웃에 실패했습니다/)).toBeInTheDocument();
    expect(screen.getByText('쿠키팀')).toBeInTheDocument();
    expect(screen.queryByLabelText('팀 키 또는 개인 키')).toBeNull();

    failLogout = false;
    fireEvent.click(logout);
    await screen.findAllByRole('button', { name: '시작하기' });
  });

  it('예전 버전이 localStorage에 남긴 키는 한 번만 세션으로 바꾸고 바로 지운다', async () => {
    localStorage.setItem('teamai_access_key', 'tai_m_LEGACYKEY12345678901234567890');
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
      if (url === '/api/me') {
        return jsonResponse({ kind: 'TEAM', team: { id: 'team-1', name: '옮긴팀', createdAt: '2026-11-24T02:00:00Z' }, member: null });
      }
      return jsonResponse([]);
    });

    render(<App />);
    expect(localStorage.getItem('teamai_access_key')).toBeNull();
    await screen.findByText('옮긴팀');
    expect(loginBodies).toEqual(['tai_m_LEGACYKEY12345678901234567890']);

    cleanup();
    render(<App />);
    await screen.findByText('옮긴팀');
    expect(loginBodies).toHaveLength(1);
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('첫 화면에서 기록·공유 안내를 보여주고 새 팀을 만들면 팀 키를 표시한다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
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
    await screen.findByText('같은 저장소를 고치는 팀의', { exact: false });
    expect(screen.getByText('원문 기본 비전송')).toBeInTheDocument();
    expect(screen.getByText(/프롬프트 원문은 기본으로 서버에 보내지 않습니다/)).toBeInTheDocument();

    // 인터랙티브 ⌘K 검색 칩 전환 확인
    fireEvent.click(screen.getByRole('button', { name: 'Reservation.java' }));
    expect(screen.getByText(/파일 이력 · 세션 3건/)).toBeInTheDocument();

    await openStartView();
    fireEvent.click(screen.getByRole('button', { name: '소개 화면으로 돌아가기' }));
    expect(screen.getByText('팀 데이터를 다루는 기본 원칙')).toBeInTheDocument();

    await openStartView();
    fireEvent.click(screen.getByRole('tab', { name: '새 팀 만들기' }));
    fireEvent.change(screen.getByLabelText('팀 이름'), { target: { value: '캡스톤 1팀' } });
    fireEvent.click(screen.getByRole('button', { name: '새 팀 만들기' }));

    await waitFor(() => {
      expect(screen.getByText('tai_t_TESTTEAMKEY12345678901234567890')).toBeInTheDocument();
    });
    expect(screen.getByRole('button', { name: '키 파일 내려받기' })).toBeInTheDocument();
  });

  it('접속 방식 탭을 전환하면 팀 이름 입력칸은 비밀번호 입력칸과 다른 새 DOM 요소로 생성된다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => sessionGate(String(input), init) ?? jsonResponse([]));
    render(<App />);
    await openStartView();

    const passwordInput = screen.getByLabelText('팀 키 또는 개인 키');
    expect(passwordInput).toHaveAttribute('type', 'password');

    fireEvent.click(screen.getByRole('tab', { name: '새 팀 만들기' }));

    const teamNameInput = screen.getByLabelText('팀 이름');
    expect(teamNameInput).toHaveAttribute('type', 'text');
    expect(teamNameInput).not.toBe(passwordInput);
  });

  it('초기 상태 확인이 500으로 실패해도 소개 화면을 유지하고, 시작하기 화면에서는 상단 시작하기 대신 소개 화면 버튼을 보인다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/me') return jsonResponse({ error: 'proxy error' }, 500);
      return sessionGate(url, init) ?? jsonResponse([]);
    });

    render(<App />);
    await screen.findByText('같은 저장소를 고치는 팀의', { exact: false });
    expect(screen.getByText('다음 AI 세션에 어제의 맥락을 자동으로 건넵니다')).toBeInTheDocument();
    expect(screen.getByText('공용 규칙은 팀원이 교차 승인하고, 경계와 N+1은 자동 검사합니다')).toBeInTheDocument();
    expect(screen.getByText('협업의 모든 흐름을 한 곳에 모았습니다')).toBeInTheDocument();
    expect(screen.getByText('지금 팀 작업 공간을 시작하세요')).toBeInTheDocument();

    await openStartView();
    expect(screen.queryByRole('button', { name: '시작하기' })).toBeNull();
    expect(screen.getByRole('button', { name: '소개 화면' })).toBeInTheDocument();
    expect(screen.queryByRole('alert')).toBeNull();

    // 잘못된 키를 직접 제출하면 로그인 오류 배너가 표시된다.
    fireEvent.change(screen.getByLabelText('팀 키 또는 개인 키'), { target: { value: 'bad-key' } });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));
    expect(await screen.findByText('키가 올바르지 않습니다.')).toBeInTheDocument();
  });

  it('팀 키로 접속하면 팀원을 추가하고 개인 키와 .teamai/key 설정 방법을 한 화면에 보여준다', async () => {
    const members: Array<Record<string, unknown>> = [];
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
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
    await openStartView();
    fireEvent.change(screen.getByLabelText('팀 키 또는 개인 키'), {
      target: { value: 'tai_t_TESTTEAMKEY12345678901234567890' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));

    await waitFor(() => {
      expect(screen.getByText('팀원 추가 및 개인 키 발급')).toBeInTheDocument();
    });

    fireEvent.change(screen.getByLabelText('팀원 이름'), { target: { value: '김민수' } });
    fireEvent.click(screen.getByRole('button', { name: '팀원 추가하고 키 발급' }));

    await waitFor(() => {
      expect(screen.getByText('tai_m_MEMBERKEY1234567890123456789012')).toBeInTheDocument();
      expect(screen.getByText('김민수 님이 붙여 넣을 설정 명령')).toBeInTheDocument();
    });
    const origin = window.location.origin;
    const command = `bash .teamai/setup.sh --server '${origin}' --web '${origin}' --key-file '~/Downloads/teamai-key-김민수.txt'`;
    expect(screen.getByText(command)).toBeInTheDocument();
    expect(
      screen.getByText(`bash .teamai/setup.sh --server '${origin}' --web '${origin}' --key-file '/c/Users/<Windows 사용자 이름>/Downloads/teamai-key-김민수.txt'`),
    ).toBeInTheDocument();
    expect(screen.getByText(/설치가 끝나면 받은 키 파일은 지우세요\. 메신저로 키 파일을 보낼 때는 개인 대화로만 보내세요/)).toBeInTheDocument();

    // 키 파일 받기: 브라우저 안에서 만들고 서버에 다시 요청하지 않는다.
    const blobs: Blob[] = [];
    const createObjectURL = vi.fn((b: Blob) => { blobs.push(b); return 'blob:fake'; });
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true });
    Object.defineProperty(URL, 'revokeObjectURL', { value: vi.fn(), configurable: true });
    let downloaded = '';
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      downloaded = this.download;
    });
    const callsBefore = fetchSpy.mock.calls.length;
    fireEvent.click(screen.getByRole('button', { name: '키 파일 받기' }));
    expect(downloaded).toBe('teamai-key-김민수.txt');
    const blobText = await new Promise<string>((resolve) => {
      const reader = new FileReader();
      reader.onload = () => resolve(String(reader.result));
      reader.readAsText(blobs[0]);
    });
    expect(blobText).toBe('tai_m_MEMBERKEY1234567890123456789012\n');
    // 키 파일은 브라우저에서 만든다. 서버에는 감사 기록용 '받음' 알림 하나만 가고, 키 값은 실리지 않는다(ops/01).
    const after = fetchSpy.mock.calls.slice(callsBefore);
    expect(after).toHaveLength(1);
    expect(String(after[0][0])).toMatch(/\/members\/[^/]+\/key-file-downloaded$/);
    expect(String(after[0][1]?.body ?? '')).not.toContain('tai_m_');
    clickSpy.mockRestore();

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
      const gate = sessionGate(url, init);
      if (gate) return gate;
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
    await openStartView();
    fireEvent.change(screen.getByLabelText('팀 키 또는 개인 키'), {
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
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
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
          workFlow: {
            turns: [
              { filesChanged: 2, testRuns: 0, testsFailed: 0 },
              { filesChanged: 0, testRuns: 0, testsFailed: 0 },
              { filesChanged: 1, testRuns: 3, testsFailed: 1 },
            ],
          },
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
    await openStartView();
    fireEvent.change(screen.getByLabelText('팀 키 또는 개인 키'), {
      target: { value: 'tai_m_SEOJUN_1234567890123456789012345' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));
    // 로그인 후 기본 화면은 오늘이다. 팀 기록은 위 메뉴에서 연다.
    fireEvent.click(await screen.findByRole('button', { name: '팀 기록' }));

    await waitFor(() => {
      expect(screen.getByText('김민수 님이 공유한 원문')).toBeInTheDocument();
      expect(screen.getByText('팀과 공유하기로 고른 프롬프트입니다.')).toBeInTheDocument();
    });
    // 다른 팀원 세션: 이벤트 타임라인 대신 시각 없는 작업 흐름(대화마다 한 줄)만 보인다.
    expect(screen.getByText('작업 흐름 (대화 3번)')).toBeInTheDocument();
    const flow = screen.getByRole('list', { name: '작업 흐름' });
    expect(within(flow).getAllByRole('listitem').map((li) => li.textContent)).toEqual([
      '1. 대화 · 파일 2개 수정',
      '2. 대화 · 질문만',
      '3. 대화 · 파일 1개 수정 · 테스트 3번 (실패 1)',
    ]);
  });

  it('원문 공유를 켰지만 아직 프롬프트가 없는 세션에서는 원문 미공유 배너를 표시하지 않는다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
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
    await openStartView();
    fireEvent.change(screen.getByLabelText('팀 키 또는 개인 키'), {
      target: { value: 'tai_m_MINSU_12345678901234567890123456' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));
    fireEvent.click(await screen.findByRole('button', { name: '팀 기록' }));

    await waitFor(() => {
      expect(screen.getByText('김민수의 세션')).toBeInTheDocument();
      expect(screen.getByText('세션 시작')).toBeInTheDocument();
    });

    expect(
      screen.queryByText(/원문 공유가 꺼져 있어 이 세션의 원문은 저장되지 않았습니다/),
    ).not.toBeInTheDocument();
  });

  it('개인 키로 접속 시 원문 공유가 꺼진 세션에는 안내 문구를, 기록 연결 확인에서는 최근 이벤트를 보여준다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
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
    await openStartView();
    fireEvent.change(screen.getByLabelText('팀 키 또는 개인 키'), {
      target: { value: 'tai_m_MEMBERKEY_SEOJUN_12345678901234' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));
    fireEvent.click(await screen.findByRole('button', { name: '팀 기록' }));

    await waitFor(() => {
      expect(screen.getByText('김민수의 세션')).toBeInTheDocument();
      expect(screen.getByText(/원문 공유가 꺼져 있어 이 세션의 원문은 저장되지 않았습니다/)).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: '설정' }));
    fireEvent.click(screen.getByRole('button', { name: '기록 연결 확인' }));

    await waitFor(() => {
      expect(screen.getByText(/최근 이벤트 1건이 수신되었습니다/)).toBeInTheDocument();
      expect(screen.getByText('web/src/App.tsx')).toBeInTheDocument();
    });
  });
});

describe('브라우저 뒤로가기·앞으로가기 및 보안', () => {
  beforeEach(() => {
    localStorage.clear();
    loggedIn = false;
    loginBodies.length = 0;
    window.history.replaceState(null, '', '/');
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  function mockAuthedServer() {
    return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const gate = sessionGate(url, init);
      if (gate) return gate;
      if (url === '/api/me') {
        return jsonResponse({
          kind: 'TEAM',
          team: { id: 'team-1', name: '히스토리팀', createdAt: '2026-11-24T02:00:00Z' },
          member: null,
        });
      }
      if (url.endsWith('/members')) {
        return jsonResponse([{ id: 'm1', name: '김예준', agent: 'claude-code' }]);
      }
      if (url.endsWith('/home')) {
        return jsonResponse({
          viewer: { kind: 'TEAM', memberId: null, memberName: null },
          memberCount: 1,
          workingCount: 0,
          people: [],
          overlaps: [],
          inbox: [],
          myCards: [],
          records: [],
        });
      }
      return jsonResponse([]);
    });
  }

  it('비로그인: 소개 → 시작하기 클릭 → popstate 시 소개로 복귀하고 중복 push하지 않는다', async () => {
    mockAuthedServer();
    const pushSpy = vi.spyOn(window.history, 'pushState');

    render(<App />);
    await screen.findByText(/같은 저장소를 고치는 팀의/);
    expect(window.location.pathname).toBe('/');

    fireEvent.click(screen.getAllByRole('button', { name: '시작하기' })[0]);
    expect(await screen.findByLabelText('팀 키 또는 개인 키')).toBeInTheDocument();
    expect(window.location.pathname).toBe('/');
    expect(window.location.search).toBe('?view=start');
    expect(window.history.state).toEqual({ view: 'start' });
    expect(pushSpy).toHaveBeenCalledTimes(1);

    // popstate로 '/' (landing) 복귀
    window.history.replaceState(null, '', '/');
    fireEvent(window, new PopStateEvent('popstate', { state: { view: 'landing' } }));
    expect(await screen.findByText(/같은 저장소를 고치는 팀의/)).toBeInTheDocument();
    expect(screen.queryByLabelText('팀 키 또는 개인 키')).toBeNull();
  });

  it('비로그인: ?start=1 링크로 진입하면 시작하기 화면을 연다', async () => {
    mockAuthedServer();
    window.history.replaceState(null, '', '/?start=1');

    render(<App />);
    expect(await screen.findByLabelText('팀 키 또는 개인 키')).toBeInTheDocument();
  });

  it('로그인: 오늘 → 계획판 → 팀 기록 이동 후 popstate 시 계획판 → 오늘 순차 복귀한다', async () => {
    loggedIn = true;
    mockAuthedServer();
    const pushSpy = vi.spyOn(window.history, 'pushState');

    render(<App />);
    await screen.findByText('히스토리팀');
    const nav = screen.getByRole('navigation', { name: '주요 메뉴' });
    expect(within(nav).getByRole('button', { name: '오늘' })).toHaveAttribute('aria-current', 'page');

    fireEvent.click(within(nav).getByRole('button', { name: '계획판' }));
    expect(await screen.findByText('새 작업 카드')).toBeInTheDocument();
    expect(window.location.pathname).toBe('/');
    expect(window.location.search).toBe('?tab=board');
    expect(window.history.state).toEqual({ tab: 'board' });

    // 같은 탭을 다시 눌러도 중복 push하지 않는다.
    const countAfterBoard = pushSpy.mock.calls.length;
    fireEvent.click(within(nav).getByRole('button', { name: '계획판' }));
    expect(pushSpy).toHaveBeenCalledTimes(countAfterBoard);

    fireEvent.click(within(nav).getByRole('button', { name: '팀 기록' }));
    expect(await screen.findByRole('group', { name: '팀원 필터' })).toBeInTheDocument();
    expect(window.location.pathname).toBe('/');
    expect(window.location.search).toBe('?tab=timeline');
    expect(window.history.state).toEqual({ tab: 'timeline' });

    // 1차 뒤로가기: 계획판
    window.history.replaceState({ tab: 'board' }, '', '/?tab=board');
    fireEvent(window, new PopStateEvent('popstate', { state: { tab: 'board' } }));
    expect(await screen.findByText('새 작업 카드')).toBeInTheDocument();
    expect(within(nav).getByRole('button', { name: '계획판' })).toHaveAttribute('aria-current', 'page');

    // 2차 뒤로가기: 오늘
    window.history.replaceState({ tab: 'home' }, '', '/');
    fireEvent(window, new PopStateEvent('popstate', { state: { tab: 'home' } }));
    await waitFor(() => {
      expect(within(nav).getByRole('button', { name: '오늘' })).toHaveAttribute('aria-current', 'page');
    });
  });

  it('보안: 로그아웃 후 popstate로 이전 탭 상태가 들어와도 비로그인 화면을 유지한다', async () => {
    loggedIn = true;
    mockAuthedServer();

    render(<App />);
    await screen.findByText('히스토리팀');
    const nav = screen.getByRole('navigation', { name: '주요 메뉴' });
    fireEvent.click(within(nav).getByRole('button', { name: '계획판' }));
    expect(await screen.findByText('새 작업 카드')).toBeInTheDocument();

    // 로그아웃 시 URL을 '/'로 정리
    fireEvent.click(screen.getByRole('button', { name: /키 변경\(로그아웃\)/ }));
    await screen.findAllByRole('button', { name: '시작하기' });
    expect(window.location.pathname).toBe('/');
    expect(window.location.search).toBe('');

    // 로그아웃 뒤 브라우저 뒤로가기로 이전 로그인 탭 상태({ tab: 'board' })가 들어와도 무시된다.
    window.history.replaceState({ tab: 'board' }, '', '/?tab=board');
    fireEvent(window, new PopStateEvent('popstate', { state: { tab: 'board' } }));

    expect(screen.queryByText('히스토리팀')).toBeNull();
    expect(screen.queryByText('새 작업 카드')).toBeNull();
    expect(screen.getByText(/같은 저장소를 고치는 팀의/)).toBeInTheDocument();
  });

  it('보안: 비로그인 상태에서는 ?tab=board를 무시하고, 허용되지 않은 임의 tab/view는 기본 화면으로 폴백한다', async () => {
    mockAuthedServer();
    // 1) 비로그인 + ?tab=board + ?view=invalid
    window.history.replaceState(null, '', '/?tab=board&view=https://evil.example');
    const first = render(<App />);
    expect(await screen.findByText(/같은 저장소를 고치는 팀의/)).toBeInTheDocument();
    expect(screen.queryByText('새 작업 카드')).toBeNull();

    // 비로그인 상태에서 잘못된 popstate가 와도 landing 폴백
    fireEvent(window, new PopStateEvent('popstate', { state: { view: 'javascript:alert(1)' } }));
    expect(screen.getByText(/같은 저장소를 고치는 팀의/)).toBeInTheDocument();
    first.unmount();

    // 2) 로그인 + 허용되지 않은 ?tab=evil -> 'home' 폴백
    loggedIn = true;
    window.history.replaceState(null, '', '/?tab=https://evil.example');
    render(<App />);
    await screen.findByText('히스토리팀');
    const nav = screen.getByRole('navigation', { name: '주요 메뉴' });
    expect(within(nav).getByRole('button', { name: '오늘' })).toHaveAttribute('aria-current', 'page');
    expect(window.location.search).toBe('');

    // 로그인 상태에서 popstate에 허용되지 않은 state가 와도 'home' 폴백
    fireEvent.click(within(nav).getByRole('button', { name: '계획판' }));
    expect(await screen.findByText('새 작업 카드')).toBeInTheDocument();
    window.history.replaceState(null, '', '/?tab=__proto__');
    fireEvent(window, new PopStateEvent('popstate', { state: { tab: 'evil-tab' } }));
    await waitFor(() => {
      expect(within(nav).getByRole('button', { name: '오늘' })).toHaveAttribute('aria-current', 'page');
    });
  });

  it('보안: 로그인·탭 이동·로그아웃 전 과정에서 URL과 history.state에 키(tai_)가 포함되지 않는다', async () => {
    mockAuthedServer();
    const pushSpy = vi.spyOn(window.history, 'pushState');
    const replaceSpy = vi.spyOn(window.history, 'replaceState');

    render(<App />);
    fireEvent.change(await openStartView(), {
      target: { value: 'tai_t_SECRETKEY_SHOULD_NEVER_LEAK_1234' },
    });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));
    await screen.findByText('히스토리팀');

    const nav = screen.getByRole('navigation', { name: '주요 메뉴' });
    fireEvent.click(within(nav).getByRole('button', { name: '계획판' }));
    await screen.findByText('새 작업 카드');
    fireEvent.click(within(nav).getByRole('button', { name: '설정' }));
    await screen.findByRole('navigation', { name: '설정 메뉴' });
    fireEvent.click(screen.getByRole('button', { name: /키 변경\(로그아웃\)/ }));
    await screen.findAllByRole('button', { name: '시작하기' });

    const allCalls = [...pushSpy.mock.calls, ...replaceSpy.mock.calls];
    expect(allCalls.length).toBeGreaterThan(0);
    for (const [state, , url] of allCalls) {
      expect(JSON.stringify(state ?? null)).not.toContain('tai_');
      expect(String(url ?? '')).not.toContain('tai_');
      if (url) {
        expect(String(url).startsWith('/')).toBe(true);
      }
    }
    expect(window.location.href).not.toContain('tai_');
    expect(JSON.stringify(window.history.state ?? null)).not.toContain('tai_');
  });
});
