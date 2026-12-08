import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { chooseOption } from '../test/select';
import { ObservabilityCard } from './ObservabilityCard';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

it('팀원에게 자체 대시보드 링크를 보여 주고 설정 권한은 팀장에게 제공한다', async () => {
  vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({
    enabled: true,
    settings: { mode: 'EXTERNAL', provider: 'GRAFANA', dashboardUrl: 'https://grafana.example/d/abc/site' },
    keyActive: false, points: [],
  })));
  render(<ObservabilityCard teamId="t1" accessKey="" canManage={false} />);
  expect(await screen.findByRole('link', { name: 'Grafana 대시보드 열기' }))
    .toHaveAttribute('href', 'https://grafana.example/d/abc/site');
  expect(screen.queryByLabelText('관측 모드')).toBeNull();
});

it('팀장이 기본 제공을 고르고 저장하면 빈 구간을 표시한다', async () => {
  let mode = 'OFF';
  const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_url, init) => {
    if (init?.method === 'PUT') {
      mode = JSON.parse(String(init.body)).mode;
      return new Response(null, { status: 204 });
    }
    return new Response(JSON.stringify({ enabled: true, settings: { mode }, keyActive: false, points: [] }));
  });
  render(<ObservabilityCard teamId="t1" accessKey="" canManage />);
  await chooseOption(await screen.findByRole('combobox', { name: '관측 모드' }), '기본 제공');
  fireEvent.click(screen.getByRole('button', { name: '관측 설정 저장' }));
  expect(await screen.findByText('최근 1시간에 수집된 구간이 없습니다.')).toBeInTheDocument();
  expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'PUT')).toBe(true);
});
