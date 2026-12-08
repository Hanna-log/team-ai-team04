import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { MyModelsCard } from './MyModelsCard';
import { chooseOption, optionNames, selectedText } from '../test/select';

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const catalog = {
  claudeCodeModels: [{ value: 'sonnet', label: 'sonnet (최신 Sonnet)' }, { value: 'opus', label: 'opus (최신 Opus)' }],
  claudeCodeEfforts: ['low', 'medium', 'high', 'xhigh'].map((v) => ({ value: v, label: v })),
  codexModels: [
    { value: 'gpt-6.2-sol', label: 'GPT-6.2-Sol', efforts: ['low', 'medium', 'high', 'xhigh', 'max', 'ultra'] },
    { value: 'gpt-6-luna', label: 'GPT-6-Luna', efforts: ['low', 'medium', 'high', 'xhigh', 'max'] },
  ],
  codexEfforts: ['low', 'medium', 'high', 'xhigh', 'max', 'ultra'].map((v) => ({ value: v, label: v })),
  antigravityModels: [{ value: 'gemini-4-hydrogen-high', label: 'Gemini 4 Hydrogen (High)' }],
};
const none = { claudeCode: null, claudeCodeEffort: null, codex: null, codexEffort: null, antigravity: null };

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

function mockApi(mine: object, onPut?: (body: unknown) => Response) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const url = String(input);
    if (url === '/api/agent-model-options') return json(catalog);
    if (init?.method === 'PUT') return onPut ? onPut(JSON.parse(String(init.body))) : json(JSON.parse(String(init.body)));
    return json(mine);
  });
}

const select = (name: string) => screen.getByRole('combobox', { name });
const shown = (name: string) => selectedText(select(name));

describe('내 설정: AI별 작업 모델·노력치 드롭다운', () => {
  it('맨 위 선택지는 내 기본값 따름이고, 서버 목록과 저장된 값을 보여 준다', async () => {
    mockApi({ ...none, claudeCode: 'sonnet', claudeCodeEffort: 'high' });
    render(<MyModelsCard memberKey="tai_m_x" myAgent="claude-code" />);

    await waitFor(() => expect(shown('Claude Code 모델')).toBe('sonnet (최신 Sonnet)'));
    expect(shown('Claude Code 노력치')).toBe('high');
    expect(shown('Codex 모델')).toBe('내 기본값 따름');
    for (const name of ['Claude Code 모델', 'Claude Code 노력치', 'Codex 모델', 'Codex 노력치', 'Antigravity 모델(노력치 포함)']) {
      expect((await optionNames(select(name)))[0]).toBe('내 기본값 따름');
    }
    expect(await optionNames(select('Antigravity 모델(노력치 포함)'))).toContain('Gemini 4 Hydrogen (High)');
    expect(screen.getByText('내 에이전트')).toBeInTheDocument();
    expect(screen.getByText('명령으로 시작하면 작업에도, 그 밖은 요약만')).toBeInTheDocument();
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument();
    const commands = screen.getByRole('region', { name: '내 세션 시작 명령' });
    expect(within(commands).getByText('bash .teamai/run.sh')).toBeInTheDocument();
    expect(within(commands).getByText('bash .teamai/run.sh --continue')).toBeInTheDocument();
  });

  it('고른 값과 비운 칸(null)을 보내고, Codex는 모델이 받는 노력치만 보여 준다', async () => {
    const fetchMock = mockApi({ ...none, codex: 'gpt-6.2-sol', codexEffort: 'ultra' });
    render(<MyModelsCard memberKey="tai_m_x" />);
    await waitFor(() => expect(shown('Codex 노력치')).toBe('ultra'));

    // ultra를 받지 않는 모델로 바꾸면 노력치가 비고 목록에서도 빠진다.
    await chooseOption(select('Codex 모델'), 'GPT-6-Luna');
    await waitFor(() => expect(shown('Codex 노력치')).toBe('내 기본값 따름'));
    expect(await optionNames(select('Codex 노력치'))).not.toContain('ultra');
    await chooseOption(select('Codex 노력치'), 'max');
    await chooseOption(select('Claude Code 모델'), 'opus (최신 Opus)');
    fireEvent.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(screen.getByText(/저장했습니다/)).toBeInTheDocument());
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
    expect(String(put?.[0])).toBe('/api/me/models');
    expect(JSON.parse(String(put?.[1]?.body))).toEqual({ ...none, claudeCode: 'opus', codex: 'gpt-6-luna', codexEffort: 'max' });
  });

  it('모두 내 기본값으로는 다섯 칸 모두 null을 보내고, 서버 오류 문구를 보여 준다', async () => {
    let calls = 0;
    const fetchMock = mockApi({ ...none, claudeCode: 'sonnet' }, (body) => {
      calls += 1;
      return calls === 1 ? json(body) : json({ error: 'Claude Code 모델은(는) 목록에 있는 값만 고를 수 있어요.' }, 400);
    });
    render(<MyModelsCard memberKey="tai_m_x" />);
    await waitFor(() => expect(shown('Claude Code 모델')).toBe('sonnet (최신 Sonnet)'));

    fireEvent.click(screen.getByRole('button', { name: '모두 내 기본값으로' }));
    await waitFor(() => expect(shown('Claude Code 모델')).toBe('내 기본값 따름'));
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
    expect(JSON.parse(String(put?.[1]?.body))).toEqual(none);

    await chooseOption(select('Claude Code 노력치'), 'low');
    fireEvent.click(screen.getByRole('button', { name: '저장' }));
    await waitFor(() => expect(screen.getByText(/목록에 있는 값만/)).toBeInTheDocument());
  });
});
