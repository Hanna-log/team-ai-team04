import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { EditableSessionSummary, LiveSessionSummary } from './SummaryEditor';

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const structured = { headline: '토큰 재발급 추가', status: 'in_progress' as const, done: ['재발급 API'], decisions: [], headsUp: [], remaining: ['만료 알림'] };

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

describe('세션 요약 고치기·편집 이력', () => {
  it('남의 요약에는 고치기 단추가 없고 편집 이력만 본다', () => {
    render(<EditableSessionSummary sessionPk="p1" structured={structured} summary="x" canEdit={false} accessKey="tai_m_x" />);
    expect(screen.queryByRole('button', { name: /요약 고치기/ })).toBeNull();
    expect(screen.getByRole('button', { name: /편집 이력/ })).toBeTruthy();
  });

  it('내 요약을 고치면 한 줄에 하나씩 칸으로 보내고 고친 요약을 보여 준다', async () => {
    const fetchMock = vi.fn(async (_url: string, init?: RequestInit) => {
      const body = JSON.parse(String(init?.body));
      return json({ id: 'p1', summary: '고친 글', structured: { ...body.structured, decisions: [], headsUp: [] } });
    });
    vi.stubGlobal('fetch', fetchMock);
    render(<EditableSessionSummary sessionPk="p1" structured={structured} summary="x" canEdit accessKey="tai_m_x" />);

    fireEvent.click(screen.getByRole('button', { name: /요약 고치기/ }));
    const form = screen.getByRole('form', { name: '요약 고치기' });
    fireEvent.change(within(form).getByLabelText(/한 줄 요약/), { target: { value: '재발급·만료 알림 추가' } });
    fireEvent.change(within(form).getByLabelText(/한 일/), { target: { value: '재발급 API\n만료 알림\n\n' } });
    fireEvent.change(within(form).getByLabelText(/남은 일/), { target: { value: '' } });
    fireEvent.click(within(form).getByRole('button', { name: '저장' }));

    await waitFor(() => expect(screen.getByText('재발급·만료 알림 추가')).toBeTruthy());
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe('/api/sessions/p1/summary');
    expect(init?.method).toBe('PATCH');
    expect(JSON.parse(String(init?.body)).structured).toMatchObject({
      headline: '재발급·만료 알림 추가',
      done: ['재발급 API', '만료 알림'],
      remaining: [],
    });
  });

  it('한 곳에서 고치면 같은 세션의 다른 요약 칸도 바로 바뀌고, 다른 세션은 그대로다', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (_url: string, init?: RequestInit) => {
        const body = JSON.parse(String(init?.body));
        return json({ id: 'p1', summary: '고친 글', structured: body.structured });
      }),
    );
    render(
      <>
        <EditableSessionSummary sessionPk="p1" structured={structured} summary="x" canEdit accessKey="tai_m_x" />
        <section aria-label="같은 세션">
          <LiveSessionSummary sessionPk="p1" structured={structured} summary="x" />
        </section>
        <section aria-label="다른 세션">
          <LiveSessionSummary sessionPk="p2" structured={structured} summary="x" />
        </section>
      </>,
    );

    fireEvent.click(screen.getByRole('button', { name: /요약 고치기/ }));
    const form = screen.getByRole('form', { name: '요약 고치기' });
    fireEvent.change(within(form).getByLabelText(/한 줄 요약/), { target: { value: '재발급·만료 알림 추가' } });
    fireEvent.click(within(form).getByRole('button', { name: '저장' }));

    const same = screen.getByRole('region', { name: '같은 세션' });
    await waitFor(() => expect(within(same).getByText('재발급·만료 알림 추가')).toBeTruthy());
    const other = screen.getByRole('region', { name: '다른 세션' });
    expect(within(other).queryByText('재발급·만료 알림 추가')).toBeNull();
    expect(within(other).getByText('토큰 재발급 추가')).toBeTruthy();
  });

  it('편집 이력은 누가 언제 고쳤는지와 고치기 전·후를 보여 준다', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () =>
        json([
          {
            id: 'e1',
            editedAt: '2026-12-09T08:00:00Z',
            memberId: 'm1',
            memberName: '지민',
            before: { summary: '옛 글', structured },
            after: { summary: '새 글', structured: { ...structured, headline: '재발급·만료 알림 추가' } },
          },
        ]),
      ),
    );
    render(<EditableSessionSummary sessionPk="p1" structured={structured} summary="x" canEdit={false} accessKey="tai_t_x" />);
    fireEvent.click(screen.getByRole('button', { name: /편집 이력/ }));
    const history = await screen.findByRole('region', { name: '요약 편집 이력' });
    expect(within(history).getByText(/지민님이 고침/)).toBeTruthy();
    expect(within(history).getByText('고치기 전')).toBeTruthy();
    expect(within(history).getByText('재발급·만료 알림 추가')).toBeTruthy();
  });
});
