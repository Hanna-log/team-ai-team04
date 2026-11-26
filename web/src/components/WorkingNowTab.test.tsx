import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { WorkingNowTab } from './WorkingNowTab';
import type { MeResponse, WorkingNow, WorkingNowWorker } from '@/types';

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const me = { kind: 'TEAM', team: { id: 'team-1', name: '팀' }, member: null } as unknown as MeResponse;
const ago = (min: number) => new Date(Date.now() - min * 60_000).toISOString();
const card = { id: 'c1', number: 1, title: '로그인 API 만들기' };

const yejun: WorkingNowWorker = {
  memberId: 'm1', memberName: '김예준', kind: 'AI_SESSION', agent: 'claude-code', card, planned: false, lastActiveAt: ago(12),
};
const seojun: WorkingNowWorker = {
  memberId: 'm2', memberName: '서준', kind: 'HUMAN_WORK', agent: null, card: null, planned: false, lastActiveAt: ago(3),
};

const base: WorkingNow = {
  entries: [
    {
      memberId: 'm1', memberName: '김예준', kind: 'AI_SESSION', agent: 'claude-code', card, lastActiveAt: ago(12),
      files: [
        { path: 'src/auth/LoginService.java', planned: false, overlap: false },
        { path: 'src/auth/**', planned: true, overlap: true },
      ],
    },
    {
      memberId: 'm2', memberName: '서준', kind: 'HUMAN_WORK', agent: null, card: null, lastActiveAt: ago(3),
      files: [{ path: 'src/auth/Token.java', planned: false, overlap: true }],
    },
  ],
  files: [
    { path: 'src/auth/Token.java', planned: false, overlap: true, workers: [seojun] },
    { path: 'src/auth/**', planned: true, overlap: true, workers: [{ ...yejun, planned: true }] },
    { path: 'src/auth/LoginService.java', planned: false, overlap: false, workers: [yejun] },
  ],
  lookup: null,
};

function serve(byPath: Record<string, WorkingNow['lookup']>) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
    const url = new URL(String(input), 'http://x');
    const path = url.searchParams.get('path');
    return json({ ...base, lookup: path ? byPath[path] ?? { path, workers: [] } : null });
  });
}

async function search(path: string) {
  fireEvent.change(screen.getByLabelText('이 파일 지금 고쳐도 되나요?'), { target: { value: path } });
  fireEvent.click(screen.getByRole('button', { name: '찾기' }));
  return screen.findByRole('region', { name: '경로 검색 결과' });
}

describe('지금 작업 중', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    vi.useRealTimers();
  });

  it('경로를 넣으면 그 파일을 지금 작업 중인 사람을 보여 준다', async () => {
    serve({ 'src/auth/LoginService.java': { path: 'src/auth/LoginService.java', workers: [yejun] } });
    render(<WorkingNowTab me={me} accessKey="tai_t_x" />);
    await screen.findByRole('list', { name: '팀원별 작업' });
    const result = await search('src/auth/LoginService.java');
    expect(await within(result).findByText('김예준 · Claude Code · #1 로그인 API 만들기 · 12분 전')).toBeTruthy();
    expect(within(result).getByText('지금 작업 중')).toBeTruthy();
  });

  it('카드 범위로만 걸리면 카드 범위에 포함으로 따로 보여 준다', async () => {
    serve({ 'src/auth/New.java': { path: 'src/auth/New.java', workers: [{ ...yejun, planned: true }] } });
    render(<WorkingNowTab me={me} accessKey="tai_t_x" />);
    await screen.findByRole('list', { name: '팀원별 작업' });
    const result = await search('src/auth/New.java');
    expect(await within(result).findByText('카드 범위에 포함')).toBeTruthy();
    expect(within(result).queryByText('지금 작업 중')).toBeNull();
  });

  it('아무도 없으면 없다고 보여 준다', async () => {
    serve({});
    render(<WorkingNowTab me={me} accessKey="tai_t_x" />);
    await screen.findByRole('list', { name: '팀원별 작업' });
    const result = await search('web/App.tsx');
    expect(await within(result).findByText('지금 이 파일을 작업 중인 사람이 없어요.')).toBeTruthy();
  });

  it('팀원별로 방식·카드·파일·예정 범위·직접 작업 안내를 보여 준다', async () => {
    serve({});
    render(<WorkingNowTab me={me} accessKey="tai_t_x" />);
    const list = await screen.findByRole('list', { name: '팀원별 작업' });
    expect(within(list).getByText('Claude Code')).toBeTruthy();
    expect(within(list).getByText('직접 작업')).toBeTruthy();
    expect(within(list).getByText('로그인 API 만들기')).toBeTruthy();
    expect(within(list).getByText('예정 범위')).toBeTruthy();
    expect(within(list).getByText(/git 명령\(커밋, 브랜치 이동, pull\) 때 보낸 기록이에요/)).toBeTruthy();
  });

  it('파일별 보기로 바꾸면 경로마다 작업자를 보이고 겹치는 파일을 표시한다', async () => {
    serve({});
    render(<WorkingNowTab me={me} accessKey="tai_t_x" />);
    await screen.findByRole('list', { name: '팀원별 작업' });
    fireEvent.click(screen.getByRole('button', { name: '파일별' }));
    const list = await screen.findByRole('list', { name: '파일별 작업' });
    const token = within(list).getByText('src/auth/Token.java').closest('li')!;
    expect(token.getAttribute('data-overlap')).toBe('true');
    expect(within(token).getByText('겹침')).toBeTruthy();
    const login = within(list).getByText('src/auth/LoginService.java').closest('li')!;
    expect(login.getAttribute('data-overlap')).toBeNull();
  });

  it('아무도 작업 중이 아니면 빈 상태를 보여 준다', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ entries: [], files: [], lookup: null }));
    render(<WorkingNowTab me={me} accessKey="tai_t_x" />);
    expect(await screen.findByText(/지금 작업 중인 팀원이 없어요/)).toBeTruthy();
  });

  it('불러오기에 실패하면 오류를 보여 준다', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ error: '서버 오류입니다.' }, 500));
    render(<WorkingNowTab me={me} accessKey="tai_t_x" />);
    expect(await screen.findByText('서버 오류입니다.')).toBeTruthy();
  });

  it('30초마다 다시 불러온다', async () => {
    vi.useFakeTimers();
    const fetchMock = serve({});
    render(<WorkingNowTab me={me} accessKey="tai_t_x" />);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(30_000);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    vi.useRealTimers();
    await waitFor(() => expect(screen.getByRole('list', { name: '팀원별 작업' })).toBeTruthy());
  });
});
