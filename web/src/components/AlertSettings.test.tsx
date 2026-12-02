import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AlertSettingsCard, MyDiscordIdCard } from './AlertSettings';
import type { MemberInfo } from '../types';

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const ME: MemberInfo = {
  id: 'm-1', teamId: 'team-1', name: '김예준', agent: 'claude-code', createdAt: '2026-11-26T00:00:00Z',
  keyPrefix: 'tai_m_ab', keyIssuedAt: '2026-11-26T00:00:00Z', discordUserId: null,
};

describe('실시간 알림 설정', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('종류별로 켜고 끄고, 알림 시험을 보낸다', async () => {
    let saved = { overlap: true, rules: true, check: true, webhookConfigured: true };
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const method = init?.method ?? 'GET';
      if (url === '/api/teams/team-1/alerts' && method === 'GET') return json(saved);
      if (url === '/api/teams/team-1/alerts' && method === 'PATCH') {
        saved = { ...saved, ...JSON.parse(String(init?.body)) };
        return json(saved);
      }
      if (url === '/api/teams/team-1/alerts/test') return json({ sent: true });
      return json({ error: 'unexpected' }, 404);
    });

    render(<AlertSettingsCard teamId="team-1" teamKey="tai_t_x" />);
    const rules = await screen.findByRole('checkbox', { name: /규칙 승인 요청/ });
    await waitFor(() => expect(rules).toBeChecked());
    expect(screen.getByRole('checkbox', { name: /겹침/ })).toBeChecked();

    fireEvent.click(rules);
    await waitFor(() => expect(screen.getByRole('checkbox', { name: /규칙 승인 요청/ })).not.toBeChecked());
    const patch = fetchMock.mock.calls.find(([, i]) => i?.method === 'PATCH');
    expect(JSON.parse(String(patch?.[1]?.body))).toEqual({ rules: false });

    fireEvent.click(screen.getByRole('button', { name: '알림 시험 보내기' }));
    await screen.findByText('디스코드로 시험 알림을 보냈습니다.');
  });

  it('웹훅이 없으면 시험 보내기를 막고 안내한다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      json({ overlap: true, rules: true, check: true, webhookConfigured: false }));
    render(<AlertSettingsCard teamId="team-1" teamKey="tai_t_x" />);
    await screen.findByText(/먼저 디스코드 웹훅 주소를 저장해 주세요/);
    expect(screen.getByRole('button', { name: '알림 시험 보내기' })).toBeDisabled();
  });

  it('내 디스코드 아이디를 넣고 지운다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => {
      const body = JSON.parse(String(init?.body));
      return json({ ...ME, discordUserId: body.discordUserId });
    });
    const onSaved = vi.fn(async () => {});
    render(<MyDiscordIdCard member={ME} memberKey="tai_m_x" onSaved={onSaved} />);

    fireEvent.change(screen.getByLabelText('내 디스코드 아이디(숫자)'), { target: { value: ' 123456789012345678 ' } });
    fireEvent.click(screen.getByRole('button', { name: '저장' }));
    await screen.findByText('저장했습니다. 이제 알림에서 @로 불려요.');
    expect(fetchMock.mock.calls[0][0]).toBe('/api/me/discord');
    expect(fetchMock.mock.calls[0][1]?.method).toBe('PUT');
    expect(JSON.parse(String(fetchMock.mock.calls[0][1]?.body))).toEqual({ discordUserId: '123456789012345678' });
    expect(onSaved).toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: '지우기' }));
    await screen.findByText('지웠습니다. 알림에는 이름만 나와요.');
    expect(JSON.parse(String(fetchMock.mock.calls[1][1]?.body))).toEqual({ discordUserId: null });
  });
});
