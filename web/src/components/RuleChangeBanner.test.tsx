import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { RuleChangeBanner } from './RuleChangeBanner';
import type { PendingRuleChange } from '@/types';

const base = {
  versionId: 'v1', path: 'CLAUDE.md', versionNo: 1, status: 'BASELINE', memberName: '지민', occurredAt: '2026-12-18T05:39:15Z',
  findings: [{ line: 61, kind: 'exfiltration', excerpt: '토큰은 Redis' }], suspicious: true,
} as PendingRuleChange;

describe('RuleChangeBanner', () => {
  it('숨은 지시 의심은 확인 완료로 없앨 수 있고, 실패하면 알려 준다', async () => {
    const onCheck = vi.fn().mockRejectedValueOnce(new Error('x')).mockResolvedValue(undefined);
    render(<RuleChangeBanner pending={[base]} onOpen={vi.fn()} onCheck={onCheck} />);
    fireEvent.click(screen.getByRole('button', { name: '확인 완료' }));
    expect(await screen.findByText(/바꾸지 못했어요/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '확인 완료' }));
    expect(onCheck).toHaveBeenLastCalledWith('v1');
    await waitFor(() => expect(screen.queryByText(/바꾸지 못했어요/)).toBeNull());
  });

  it('승인 대기이거나 팀 키로 접속하면 확인 완료 버튼이 없다', () => {
    const { rerender } = render(
      <RuleChangeBanner pending={[{ ...base, status: 'PENDING' }]} onOpen={vi.fn()} onCheck={vi.fn()} />,
    );
    expect(screen.queryByRole('button', { name: '확인 완료' })).toBeNull();
    rerender(<RuleChangeBanner pending={[base]} onOpen={vi.fn()} />);
    expect(screen.queryByRole('button', { name: '확인 완료' })).toBeNull();
  });
});
