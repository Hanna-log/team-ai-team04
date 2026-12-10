import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { optionNames } from '../test/select';
import { TeamManagementTab } from './TeamManagementTab';
import { TeamTimelineTab } from './TeamTimelineTab';
import { PlanBoardTab } from './PlanBoardTab';
import type { MeResponse, MemberInfo } from '../types';

function json(body: unknown, status = 200) {
  return new Response(body === null ? '' : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const me = { kind: 'TEAM', team: { id: 't1', name: '팀', createdAt: '2026-12-01T00:00:00Z' }, member: null } as MeResponse;

const yejun: MemberInfo = {
  id: 'm1', teamId: 't1', name: '김예준', agent: 'claude-code', createdAt: '2026-12-01T00:00:00Z',
  keyPrefix: 'tai_m_ab', keyIssuedAt: '2026-12-01T00:00:00Z',
};
const seo: MemberInfo = {
  id: 'm2', teamId: 't1', name: '박서연', agent: 'codex', createdAt: '2026-12-01T00:00:00Z',
  keyPrefix: null, keyIssuedAt: null, removedAt: '2026-12-01T03:00:00Z',
};

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('팀원 내보내기 (team/01)', () => {
  it('내보내기 버튼은 확인 창에서 무엇이 일어나는지 알리고, 확인하면 DELETE를 보낸다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) =>
      init?.method === 'DELETE' ? new Response(null, { status: 204 }) : json({}),
    );
    const changed = vi.fn(async () => {});
    render(<TeamManagementTab me={me} accessKey="" members={[yejun, seo]} onMembersChanged={changed} onSwitchKey={async () => {}} />);

    expect(screen.getByText('팀원 목록 (1명)')).toBeInTheDocument();
    // 나간 팀원은 접힌 목록에만 보인다.
    expect(screen.getByText('나간 팀원 (1명)')).toBeInTheDocument();
    expect(within(screen.getByRole('list', { name: '나간 팀원 목록' })).getByText(/박서연/)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '내보내기' }));
    const dialog = screen.getByRole('alertdialog', { name: '팀원 내보내기 확인' });
    expect(dialog).toHaveTextContent('김예준 님을 내보낼까요?');
    expect(dialog).toHaveTextContent('개인 키와 웹 로그인이 바로 막힙니다');
    expect(dialog).toHaveTextContent('지난 세션·직접 작업·댓글·리뷰·요약은 남고');
    expect(dialog).toHaveTextContent('맡은 카드는 담당 없음이 됩니다');

    fireEvent.click(within(dialog).getByRole('button', { name: '내보내기' }));
    await waitFor(() => expect(changed).toHaveBeenCalled());
    const del = fetchMock.mock.calls.find(([, init]) => init?.method === 'DELETE');
    expect(String(del?.[0])).toContain('/api/teams/t1/members/m1');
    expect(screen.queryByRole('alertdialog')).toBeNull();
  });

  it('키가 있는 팀원의 키 재발급은 지금 키가 끊긴다고 묻고, 취소하면 보내지 않는다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json({}));
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    render(<TeamManagementTab me={me} accessKey="" members={[yejun, seo]} onMembersChanged={async () => {}} onSwitchKey={async () => {}} />);
    fireEvent.click(screen.getByRole('button', { name: '키 재발급' }));
    expect(confirm).toHaveBeenCalledWith(expect.stringContaining('김예준의 키를 다시 발급할까요?'));
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false);
  });

  it('팀 기록에서 나간 팀원의 세션 이름 옆에 나간 팀원이 보인다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      if (String(input).includes('/api/sessions/')) {
        return json({ message: '없음' }, 404);
      }
      if (String(input).includes('/sessions')) {
        return json([
          {
            id: 's1', sessionId: 'x', memberId: 'm2', memberName: '박서연', agent: 'codex', startedAt: '2026-12-01T00:00:00Z',
            endedAt: null, closed: true, lastEventAt: '2026-12-01T01:00:00Z', promptCount: 0, toolCount: 0,
            testsPassed: 0, testsFailed: 0, lastTestResult: null, summary: null, summaryAt: null, changedFiles: [],
          },
        ]);
      }
      return json([]);
    });
    render(<TeamTimelineTab me={me} accessKey="" members={[yejun, seo]} />);
    const list = await screen.findByRole('region', { name: '세션 목록' }).catch(() => screen.findByLabelText('세션 목록'));
    await waitFor(() => expect(list).toHaveTextContent('박서연'));
    expect(list).toHaveTextContent('나간 팀원');
  });

  it('계획판 카드 활동과 담당자 고르기: 나간 팀원은 표시만 되고 고를 수 없다', async () => {
    const card = {
      id: 'c1', number: 3, teamId: 't1', title: '로그인', description: '', status: 'TODO', assignee: null, dueDate: null,
      fileScope: [], sessions: [], createdAt: '', updatedAt: '',
      activities: [
        { occurredAt: '2026-12-01T03:00:00Z', kind: 'ASSIGNEE_CHANGED', memberId: null, memberName: null, withCardId: null,
          withCardTitle: null, withMemberName: null, filePath: null, fromMemberName: '박서연', toMemberName: null },
      ],
    };
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) =>
      String(input) === '/api/teams/t1/cards' ? json([card]) : json([]),
    );
    render(<PlanBoardTab me={me} accessKey="" members={[yejun, seo]} />);
    expect(await screen.findByText(/박서연\(나간 팀원\) → \(없음\)/)).toBeInTheDocument();
    const names = await optionNames(screen.getByRole('combobox', { name: '로그인 담당자' }));
    expect(names).not.toContain('박서연');
    expect(names).toContain('김예준');
  });
});
