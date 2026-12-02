import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { IntegrationKeyCard } from './IntegrationKeyCard';

function json(body: unknown, status = 200) {
  return new Response(body === null ? '' : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('IntegrationKeyCard', () => {
  it('발급하면 새 연동 키를 한 번만 보여 주고, 다시 그리면 접두사만 보인다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => {
      if (init?.method === 'POST') {
        return json({ active: true, keyPrefix: 'tai_i_AbCd', issuedAt: '2026-11-27T01:00:00Z', key: 'tai_i_AbCdSecretValue' }, 201);
      }
      return json({ active: false, keyPrefix: null, issuedAt: null, key: null });
    });
    render(<IntegrationKeyCard teamId="t1" teamKey="tai_t_x" />);
    const region = screen.getByRole('region', { name: '연동 키(GitHub Action용)' });
    expect(region).toHaveTextContent('TEAMAI_INTEGRATION_KEY');
    fireEvent.click(await screen.findByRole('button', { name: '연동 키 발급' }));
    expect(await screen.findByText('tai_i_AbCdSecretValue')).toBeInTheDocument();
    const post = fetchMock.mock.calls.find(([, init]) => init?.method === 'POST');
    expect(String(post?.[0])).toContain('/api/teams/t1/integration-key');
    expect(screen.getByRole('button', { name: '연동 키 재발급' })).toBeInTheDocument();

    cleanup();
    fetchMock.mockImplementation(async () =>
      json({ active: true, keyPrefix: 'tai_i_AbCd', issuedAt: '2026-11-27T01:00:00Z', key: null }),
    );
    render(<IntegrationKeyCard teamId="t1" teamKey="tai_t_x" />);
    expect(await screen.findByText('tai_i_AbCd…')).toBeInTheDocument();
    expect(screen.queryByText('tai_i_AbCdSecretValue')).toBeNull();
  });

  it('쓰는 중인 키를 재발급·폐기할 때는 한 번 묻고, 취소하면 아무것도 보내지 않는다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      json({ active: true, keyPrefix: 'tai_i_AbCd', issuedAt: '2026-11-27T01:00:00Z', key: null }),
    );
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    render(<IntegrationKeyCard teamId="t1" teamKey="tai_t_x" />);
    fireEvent.click(await screen.findByRole('button', { name: '연동 키 재발급' }));
    fireEvent.click(screen.getByRole('button', { name: '폐기' }));
    expect(confirm).toHaveBeenCalledTimes(2);
    expect(confirm.mock.calls[0][0]).toContain('지금 연동 키는 바로 쓸 수 없게');
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST' || init?.method === 'DELETE')).toBe(false);
  });
});
