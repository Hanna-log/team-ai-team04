import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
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

describe('내 설정: AI별 요약 모델', () => {
  it('AI마다 요약 모델 하나씩만 고르고, 비운 칸은 가벼운 기본 모델을 보여 준다', async () => {
    mockApi({ ...none, claudeCode: 'sonnet', claudeCodeEffort: 'high' });
    render(<MyModelsCard memberKey="tai_m_x" myAgent="claude-code" />);

    await waitFor(() => expect(shown('Claude Code 내 에이전트')).toBe('sonnet (최신 Sonnet)'));
    expect(shown('Codex')).toBe('기본: GPT-6-Luna');
    expect((await optionNames(select('Antigravity')))[0]).toBe('기본: Gemini 4 Hydrogen (Low)');
    expect(await optionNames(select('Antigravity'))).toContain('Gemini 4 Hydrogen (High)');
    expect(screen.queryByRole('combobox', { name: /노력치/ })).toBeNull();
    expect(screen.getByRole('region', { name: 'AI별 요약 모델' })).toBeInTheDocument();
    expect(screen.getByText(/작업 모델은 그대로/)).toBeInTheDocument();
    expect(screen.getByText('/teamai-summary-model 모델')).toBeInTheDocument();
  });

  it('고른 모델을 보내고 화면에 없는 노력치는 원래 값 그대로 보낸다(새 Codex 모델이 안 받는 노력치만 비움)', async () => {
    const fetchMock = mockApi({ ...none, claudeCodeEffort: 'high', codex: 'gpt-6.2-sol', codexEffort: 'ultra' });
    render(<MyModelsCard memberKey="tai_m_x" />);
    await waitFor(() => expect(shown('Codex')).toBe('GPT-6.2-Sol'));

    await chooseOption(select('Codex'), 'GPT-6-Luna');
    await chooseOption(select('Claude Code'), 'opus (최신 Opus)');
    fireEvent.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(screen.getByText(/저장했습니다/)).toBeInTheDocument());
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
    expect(String(put?.[0])).toBe('/api/me/models');
    expect(JSON.parse(String(put?.[1]?.body))).toEqual({ ...none, claudeCode: 'opus', claudeCodeEffort: 'high', codex: 'gpt-6-luna', summaryFrequency: 'every', activityUnit: 'minute', githubLogin: null });
  });

  it('모두 기본 모델로는 모델 세 칸만 비우고, 서버 오류 문구를 보여 준다', async () => {
    let calls = 0;
    const fetchMock = mockApi({ ...none, claudeCode: 'sonnet', claudeCodeEffort: 'low' }, (body) => {
      calls += 1;
      return calls === 1 ? json(body) : json({ error: 'Claude Code 모델은(는) 목록에 있는 값만 고를 수 있어요.' }, 400);
    });
    render(<MyModelsCard memberKey="tai_m_x" />);
    await waitFor(() => expect(shown('Claude Code')).toBe('sonnet (최신 Sonnet)'));

    fireEvent.click(screen.getByRole('button', { name: '모두 기본 모델로' }));
    await waitFor(() => expect(shown('Claude Code')).toBe('기본: haiku'));
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
    expect(JSON.parse(String(put?.[1]?.body))).toEqual({ ...none, claudeCodeEffort: 'low', summaryFrequency: 'every', activityUnit: 'minute', githubLogin: null });

    await chooseOption(select('Claude Code'), 'opus (최신 Opus)');
    fireEvent.click(screen.getByRole('button', { name: '저장' }));
    await waitFor(() => expect(screen.getByText(/목록에 있는 값만/)).toBeInTheDocument());
  });

  it('요약 횟수는 기본이 답변마다이고, 줄이기로 바꿔 저장하면 reduced를 보낸다(옛 서버처럼 값이 없어도 답변마다)', async () => {
    const fetchMock = mockApi({ ...none });
    render(<MyModelsCard memberKey="tai_m_x" />);
    await waitFor(() => expect(shown('요약 횟수')).toBe('답변이 끝날 때마다·세션 끝 (기본)'));

    await chooseOption(select('요약 횟수'), /줄이기/);
    fireEvent.click(screen.getByRole('button', { name: '저장' }));
    await waitFor(() => expect(screen.getByText(/저장했습니다/)).toBeInTheDocument());
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
    expect(JSON.parse(String(put?.[1]?.body)).summaryFrequency).toBe('reduced');
    expect(shown('요약 횟수')).toMatch(/^줄이기/);
    expect(await optionNames(select('요약 횟수'))).toEqual([
      '답변이 끝날 때마다·세션 끝 (기본)',
      '줄이기: 30분마다·브랜치 바꿀 때·세션 끝 (Antigravity는 10분마다)',
      '최소: 1시간마다·브랜치 바꿀 때·세션 끝 (Antigravity는 30분마다)',
    ]);
  });

  it('서버가 minimal을 주면 최소로 보여 준다', async () => {
    mockApi({ ...none, summaryFrequency: 'minimal' });
    render(<MyModelsCard memberKey="tai_m_x" />);
    await waitFor(() => expect(shown('요약 횟수')).toMatch(/^최소/));
  });

  it('활동 시각 공개 단위는 기본이 분 단위이고, 1시간으로 바꿔 저장하면 1h를 보낸다', async () => {
    const fetchMock = mockApi({ ...none });
    render(<MyModelsCard memberKey="tai_m_x" />);
    const label = '다른 팀원에게 보이는 내 활동 시각';
    await waitFor(() => expect(shown(label)).toBe('분 단위 (기본)'));
    expect(await optionNames(select(label))).toEqual(['분 단위 (기본)', '30분 단위', '1시간 단위', '2시간 단위', '3시간 단위']);

    await chooseOption(select(label), /^1시간 단위/);
    fireEvent.click(screen.getByRole('button', { name: '저장' }));
    await waitFor(() => expect(screen.getByText(/저장했습니다/)).toBeInTheDocument());
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
    expect(JSON.parse(String(put?.[1]?.body)).activityUnit).toBe('1h');
  });
});
