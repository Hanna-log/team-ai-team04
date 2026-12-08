import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { chooseOption } from '../test/select';
import { DigestSettingsCard } from './DigestSettingsCard';

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

describe('매일 진행 요약 설정', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('웹훅 주소와 시각을 저장하면 끝 글자만 보이고 지금 보내 보기를 할 수 있다', async () => {
    let saved = { configured: false, webhookHint: null as string | null, sendHour: 9, enabled: false, timeZone: 'Asia/Seoul' };
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      const method = init?.method ?? 'GET';
      if (url === '/api/teams/team-1/digest' && method === 'GET') return json(saved);
      if (url === '/api/teams/team-1/digest' && method === 'PATCH') {
        const body = JSON.parse(String(init?.body));
        saved = { ...saved, configured: true, webhookHint: '…wxyz', sendHour: body.sendHour, enabled: body.enabled };
        return json(saved);
      }
      if (url === '/api/teams/team-1/digest/test') return json({ messages: 2 });
      return json({ error: 'unexpected' }, 404);
    });

    render(<DigestSettingsCard teamId="team-1" teamKey="tai_t_x" />);
    const test = await screen.findByRole('button', { name: '지금 보내 보기' });
    expect(test).toBeDisabled();

    fireEvent.change(screen.getByLabelText('디스코드 웹훅 주소'), {
      target: { value: 'https://discord.com/api/webhooks/1/abcwxyz' },
    });
    await chooseOption(screen.getByRole('combobox', { name: '보내는 시각' }), '08:00');
    fireEvent.click(screen.getByRole('button', { name: '저장' }));

    await screen.findByText('저장했습니다.');
    const patch = fetchMock.mock.calls.find(([, i]) => i?.method === 'PATCH');
    expect(JSON.parse(String(patch?.[1]?.body))).toEqual({
      webhookUrl: 'https://discord.com/api/webhooks/1/abcwxyz',
      sendHour: 8,
      enabled: true,
    });
    expect(screen.getByText('…wxyz')).toBeInTheDocument();
    expect(screen.getByLabelText('디스코드 웹훅 주소')).toHaveValue('');

    fireEvent.click(screen.getByRole('button', { name: '지금 보내 보기' }));
    await waitFor(() => expect(screen.getByText('디스코드로 메시지 2개를 보냈습니다.')).toBeInTheDocument());
  });
});
