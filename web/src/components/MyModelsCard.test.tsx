import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { MyModelsCard } from './MyModelsCard';

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('내 설정: AI별 작업 모델', () => {
  it('받아 온 값을 보여 주고, 비운 칸은 null(내 기본값)로 보낸다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => {
      if (init?.method === 'PUT') return json({ claudeCode: 'opus', codex: null, antigravity: null });
      return json({ claudeCode: 'sonnet', codex: null, antigravity: 'gemini-x' });
    });
    render(<MyModelsCard memberKey="tai_m_x" myAgent="claude-code" />);

    const claude = (await screen.findByLabelText('Claude Code 모델')) as HTMLInputElement;
    await waitFor(() => expect(claude.value).toBe('sonnet'));
    expect((screen.getByLabelText('Antigravity 모델') as HTMLInputElement).value).toBe('gemini-x');
    expect(screen.getByText('내 에이전트')).toBeInTheDocument();
    expect(screen.getByText('요약만')).toBeInTheDocument();
    expect(screen.getAllByText('비어 있음 · 내 기본값을 따라요(아무것도 쓰지 않음)')).toHaveLength(1);

    fireEvent.change(claude, { target: { value: ' opus ' } });
    fireEvent.change(screen.getByLabelText('Antigravity 모델'), { target: { value: '' } });
    fireEvent.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(screen.getByText(/저장했습니다/)).toBeInTheDocument());
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
    expect(String(put?.[0])).toBe('/api/me/models');
    expect(JSON.parse(String(put?.[1]?.body))).toEqual({ claudeCode: 'opus', codex: null, antigravity: null });
  });

  it('모두 비우기는 세 칸 모두 null로 보내고, 서버 오류 문구를 보여 준다', async () => {
    let calls = 0;
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) => {
      if (init?.method === 'PUT') {
        calls += 1;
        return calls === 1
          ? json({ claudeCode: null, codex: null, antigravity: null })
          : json({ error: 'Codex 모델 이름은 100자 이하의 영문·숫자와 . _ - : / @ ( ) [ ] 빈칸만 쓸 수 있어요.' }, 400);
      }
      return json({ claudeCode: 'sonnet', codex: 'gpt-x', antigravity: null });
    });
    render(<MyModelsCard memberKey="tai_m_x" />);
    await waitFor(() => expect((screen.getByLabelText('Codex 모델') as HTMLInputElement).value).toBe('gpt-x'));

    fireEvent.click(screen.getByRole('button', { name: '모두 비우기' }));
    await waitFor(() => expect((screen.getByLabelText('Codex 모델') as HTMLInputElement).value).toBe(''));
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
    expect(JSON.parse(String(put?.[1]?.body))).toEqual({ claudeCode: null, codex: null, antigravity: null });

    fireEvent.change(screen.getByLabelText('Codex 모델'), { target: { value: 'bad"name' } });
    fireEvent.click(screen.getByRole('button', { name: '저장' }));
    await waitFor(() => expect(screen.getByText(/Codex 모델 이름은/)).toBeInTheDocument());
  });
});
