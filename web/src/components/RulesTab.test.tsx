import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { RuleChangeBanner } from './RuleChangeBanner';
import { RulesTab } from './RulesTab';
import type { MeResponse } from '@/types';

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
});
