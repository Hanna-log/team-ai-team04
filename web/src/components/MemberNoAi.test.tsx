import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { chooseOption, optionNames, selectedText } from '../test/select';
import { TeamManagementTab } from './TeamManagementTab';
import { MemberConnectionList } from './MemberConnectionList';
import { WorkingNowTab } from './WorkingNowTab';
import type { MeResponse, MemberInfo, WorkingNow } from '../types';

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const team = { id: 't1', name: '팀', createdAt: '2026-12-01T00:00:00Z' };
const teamMe = { kind: 'TEAM', team, member: null } as MeResponse;

const yejun: MemberInfo = {
  id: 'm1', teamId: 't1', name: '김예준', agent: 'claude-code', createdAt: '2026-12-01T00:00:00Z',
  keyPrefix: 'tai_m_ab', keyIssuedAt: '2026-12-01T00:00:00Z',
};
const harin: MemberInfo = { ...yejun, id: 'm4', name: '최하린', agent: 'none' };

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('AI 안 쓰는 팀원 (demo/05)', () => {
  it('팀원 등록에서 에이전트를 없음(AI 안 씀)으로 고르면 none으로 보낸다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/teams/t1/members' && init?.method === 'POST') return json({ ...harin }, 201);
      if (url.endsWith('/keys')) return json({ memberId: 'm4', memberName: '최하린', memberKey: 'tai_m_x', issuedAt: '' }, 201);
      return json({});
    });
    render(<TeamManagementTab me={teamMe} accessKey="" members={[yejun]} onMembersChanged={async () => {}} onSwitchKey={async () => {}} />);

    fireEvent.change(screen.getByLabelText('팀원 이름'), { target: { value: '최하린' } });
    const agent = screen.getByRole('combobox', { name: '사용 에이전트' });
    expect(await optionNames(agent)).toContain('없음(AI 안 씀, 직접 작업만)');
    await chooseOption(agent, '없음(AI 안 씀, 직접 작업만)');
    expect(screen.getByText(/AI 세션 대신 IntelliJ 편집과 Git 커밋/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '팀원 추가하고 키 발급' }));

    await waitFor(() => expect(fetchMock.mock.calls.some(([u]) => String(u).endsWith('/keys'))).toBe(true));
    const add = fetchMock.mock.calls.find(([u, init]) => String(u) === '/api/teams/t1/members' && init?.method === 'POST');
    expect(JSON.parse(String(add?.[1]?.body))).toEqual({ name: '최하린', agent: 'none' });
  });

  it('팀 키로 팀원 목록에서 에이전트를 AI 안 씀으로 바꾸면 PUT을 보내고 목록을 다시 읽는다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json({ ...yejun, agent: 'none' }));
    const changed = vi.fn(async () => {});
    render(<TeamManagementTab me={teamMe} accessKey="" members={[yejun]} onMembersChanged={changed} onSwitchKey={async () => {}} />);

    const select = screen.getByRole('combobox', { name: '김예준 에이전트' });
    expect(selectedText(select)).toBe('Claude Code');
    await chooseOption(select, 'AI 안 씀');

    await waitFor(() => expect(changed).toHaveBeenCalled());
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
    expect(String(put?.[0])).toBe('/api/teams/t1/members/m1/agent');
    expect(JSON.parse(String(put?.[1]?.body))).toEqual({ agent: 'none' });
  });

  it('개인 키로 보면 팀원 목록에 AI 안 씀 배지로 보이고 바꾸는 상자는 없다', () => {
    const memberMe = { kind: 'MEMBER', team, member: yejun } as MeResponse;
    render(<TeamManagementTab me={memberMe} accessKey="" members={[yejun, harin]} onMembersChanged={async () => {}} onSwitchKey={async () => {}} />);
    const row = screen.getByText('최하린').closest('tr') as HTMLElement;
    expect(within(row).getByText('AI 안 씀')).toBeInTheDocument();
    expect(screen.queryByRole('combobox', { name: '최하린 에이전트' })).toBeNull();
  });

  it('연결 확인 줄에 AI 안 씀이 붙는다', async () => {
    const now = new Date().toISOString();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      json([{ memberId: 'm4', gitAt: null, intellijAt: now, aiAt: null, diagnosticAt: null }]),
    );
    render(<MemberConnectionList teamId="t1" members={[harin]} />);
    const list = await screen.findByRole('list');
    expect(within(list).getByText(/도구 IntelliJ · AI 안 씀/)).toBeInTheDocument();
  });

  it('지금 작업 중에서 AI 안 씀 팀원의 직접 작업에 AI 안 씀 배지가 붙는다', async () => {
    const data: WorkingNow = {
      entries: [{ memberId: 'm4', memberName: '최하린', kind: 'HUMAN_WORK', agent: null, card: null,
        files: [{ path: 'Admin.tsx', planned: false, overlap: false }], lastActiveAt: new Date().toISOString() }],
      files: [],
    } as unknown as WorkingNow;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json(data));
    render(<WorkingNowTab me={teamMe} accessKey="" members={[yejun, harin]} />);
    const card = (await screen.findByText('최하린')).closest('li') as HTMLElement;
    expect(within(card).getByText('직접 작업')).toBeInTheDocument();
    expect(within(card).getByText('AI 안 씀')).toBeInTheDocument();
  });
});
