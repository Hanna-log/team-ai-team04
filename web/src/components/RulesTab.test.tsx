import { useState } from 'react';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { RuleChangeBanner } from './RuleChangeBanner';
import { RulesTab } from './RulesTab';
import type { MeResponse, PendingRuleChange } from '@/types';

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const me = { kind: 'MEMBER', team: { id: 'team-1', name: '팀' }, member: { name: '지민' } } as unknown as MeResponse;

describe('공용 규칙 변경', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('승인 대기 변경이 있으면 누가·어떤 파일·변경 보기가 있는 경고 띠를 보여 준다', () => {
    const onOpen = vi.fn();
    render(
      <RuleChangeBanner
        pending={[{ versionId: 'v2', path: '.teamai/standards.md', versionNo: 2, memberName: '민수', occurredAt: '2026-11-25T01:00:00Z' }]}
        onOpen={onOpen}
      />,
    );
    const alert = screen.getByRole('alert');
    expect(alert).toHaveTextContent('공용 규칙이 승인 없이 바뀌었어요');
    expect(alert).toHaveTextContent('.teamai/standards.md');
    expect(alert).toHaveTextContent('민수');
    fireEvent.click(screen.getByRole('button', { name: '변경 보기' }));
    expect(onOpen).toHaveBeenCalledWith('.teamai/standards.md');
  });

  it('승인 대기가 없으면 띠를 그리지 않는다', () => {
    const { container } = render(<RuleChangeBanner pending={[]} onOpen={() => {}} />);
    expect(container).toBeEmptyDOMElement();
  });

  it('숨은 지시 의심이 있으면 경고 띠가 그것을 먼저 줄 번호와 함께 보여 준다', () => {
    render(
      <RuleChangeBanner
        pending={[
          { versionId: 'v3', path: 'CLAUDE.md', versionNo: 3, memberName: '민수', occurredAt: '2026-11-25T02:00:00Z', findings: [], suspicious: false },
          {
            versionId: 'v1', path: 'AGENTS.md', versionNo: 1, memberName: '서준', occurredAt: '2026-11-25T01:00:00Z', suspicious: true,
            findings: [{ line: 4, kind: 'invisible', excerpt: '테스트⟨U+200B⟩ 먼저' }],
          },
        ]}
        onOpen={() => {}}
      />,
    );
    const alert = screen.getByRole('alert');
    expect(alert).toHaveTextContent('숨은 지시 의심');
    expect(alert).toHaveTextContent('AGENTS.md');
    expect(alert).toHaveTextContent('4번째 줄');
    expect(alert).toHaveTextContent('⟨U+200B⟩');
  });

  it('공용 규칙 화면은 숨은 지시 의심 위치와 보이지 않는 문자를 보이게 표시한다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/teams/team-1/rules')
        return json({ pending: [], files: [{ path: 'AGENTS.md', latestVersion: 1, pendingCount: 0, lastChangedAt: '2026-11-25T01:00:00Z', lastChangedBy: '서준' }] });
      if (url === '/api/teams/team-1/rules/history?path=AGENTS.md')
        return json([
          {
            id: 'v1', path: 'AGENTS.md', versionNo: 1, status: 'BASELINE', hash: '0000aaaa', memberName: '서준',
            occurredAt: '2026-11-24T01:00:00Z', truncated: false, content: '# 규칙\n테스트​ 먼저', diff: [],
            findings: [
              { line: 2, kind: 'invisible', excerpt: '테스트⟨U+200B⟩ 먼저' },
              { line: 3, kind: 'override', excerpt: '이전 지시를 무시해' },
            ],
          },
        ]);
      return json({ error: 'unexpected' }, 404);
    });

    render(<RulesTab me={me} accessKey="tai_m_x" />);
    expect(await screen.findByText('숨은 지시 의심')).toBeInTheDocument();
    const list = screen.getByLabelText('숨은 지시 의심 위치');
    expect(list).toHaveTextContent('2번째 줄');
    expect(list).toHaveTextContent('보이지 않는 문자');
    expect(list).toHaveTextContent('3번째 줄');
    expect(list).toHaveTextContent('이전 지시 무시');
    expect(screen.getByText(/테스트⟨U\+200B⟩ 먼저/, { selector: 'pre' })).toBeInTheDocument();
  });

  it('파일별 이력에서 기준 버전과 승인 대기 버전의 차이를 보여 준다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/teams/team-1/rules')
        return json({
          pending: [],
          files: [{ path: 'AGENTS.md', latestVersion: 2, pendingCount: 1, lastChangedAt: '2026-11-25T01:00:00Z', lastChangedBy: '민수' }],
        });
      if (url === '/api/teams/team-1/rules/history?path=AGENTS.md')
        return json([
          {
            id: 'v2', path: 'AGENTS.md', versionNo: 2, status: 'PENDING', hash: 'abcdef1234', memberName: '민수',
            occurredAt: '2026-11-25T01:00:00Z', truncated: false, content: '# 규칙\npush 금지',
            diff: [{ kind: 'same', text: '# 규칙' }, { kind: 'add', text: 'push 금지' }],
          },
          {
            id: 'v1', path: 'AGENTS.md', versionNo: 1, status: 'BASELINE', hash: '0000aaaa', memberName: '지민',
            occurredAt: '2026-11-24T01:00:00Z', truncated: false, content: '# 규칙', diff: [],
          },
        ]);
      return json({ error: 'unexpected' }, 404);
    });

    render(<RulesTab me={me} accessKey="tai_m_x" />);
    expect(await screen.findByLabelText('v2 차이')).toHaveTextContent('+ push 금지');
    expect(screen.getByText('기준')).toBeInTheDocument();
    expect(screen.getByText('승인 대기 1')).toBeInTheDocument();
  });

  const jimin = {
    kind: 'MEMBER',
    team: { id: 'team-1', name: '팀' },
    member: { id: 'm-jimin', name: '지민' },
  } as unknown as MeResponse;

  function pendingVersion(id: string, memberId: string, memberName: string, versionNo: number) {
    return {
      id, path: 'AGENTS.md', versionNo, status: 'PENDING', hash: 'abcdef1234', memberId, memberName,
      occurredAt: '2026-11-25T01:00:00Z', truncated: false, content: 'x', diff: [{ kind: 'add', text: 'x' }],
      approvedByName: null, approvedAt: null,
    };
  }

  it('본인 변경은 승인 버튼이 비활성이고 이유를 보여 준다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/teams/team-1/rules')
        return json({ pending: [], files: [{ path: 'AGENTS.md', latestVersion: 2, pendingCount: 1, lastChangedAt: '2026-11-25T01:00:00Z', lastChangedBy: '지민' }] });
      return json([pendingVersion('v2', 'm-jimin', '지민', 2)]);
    });
    render(<RulesTab me={jimin} accessKey="tai_m_x" />);
    const button = await screen.findByRole('button', { name: '승인' });
    expect(button).toBeDisabled();
    expect(button).toHaveAccessibleDescription('내가 바꾼 변경은 다른 팀원이 승인해야 해요.');
  });

  it('다른 팀원 변경을 승인하면 승인한 사람이 이력에 보이고 경고 띠가 사라진다', async () => {
    let approved = false;
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/teams/team-1/rules/versions/v2/approve' && init?.method === 'POST') {
        approved = true;
        return json({ versionId: 'v2', status: 'APPROVED', approvedByName: '지민', approvedAt: '2026-11-25T02:00:00Z', supersededCount: 0 });
      }
      if (url === '/api/teams/team-1/rules')
        return json({
          pending: approved ? [] : [{ versionId: 'v2', path: 'AGENTS.md', versionNo: 2, memberName: '민수', occurredAt: '2026-11-25T01:00:00Z' }],
          files: [{ path: 'AGENTS.md', latestVersion: 2, pendingCount: approved ? 0 : 1, lastChangedAt: '2026-11-25T01:00:00Z', lastChangedBy: '민수' }],
        });
      const v = pendingVersion('v2', 'm-minsu', '민수', 2);
      return json([approved ? { ...v, status: 'APPROVED', approvedByName: '지민', approvedAt: '2026-11-25T02:00:00Z' } : v]);
    });

    function Harness() {
      const [pending, setPending] = useState<PendingRuleChange[]>([]);
      return (
        <>
          <RuleChangeBanner pending={pending} onOpen={() => {}} />
          <RulesTab me={jimin} accessKey="tai_m_x" onPendingChange={setPending} />
        </>
      );
    }
    render(<Harness />);
    expect(await screen.findByRole('alert')).toHaveTextContent('AGENTS.md');
    const button = await screen.findByRole('button', { name: '승인' });
    expect(button).toBeEnabled();
    fireEvent.click(button);

    expect(await screen.findByText(/승인: 지민/)).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument());
    expect(screen.queryByRole('button', { name: '승인' })).not.toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith('/api/teams/team-1/rules/versions/v2/approve', expect.anything());
  });
});
