import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { CardThreadPanel, mentionQuery } from './CardThreadPanel';
import type { CardThreadItem, MemberInfo } from '../types';

const members: MemberInfo[] = [
  { id: 'm1', teamId: 't', name: '김예준', agent: 'claude-code', createdAt: '', keyPrefix: null } as unknown as MemberInfo,
  { id: 'm2', teamId: 't', name: '박서연', agent: 'codex', createdAt: '', keyPrefix: null } as unknown as MemberInfo,
];

function json(body: unknown, status = 200) {
  return new Response(body === null ? '' : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const base = { memberName: null, session: null, overlap: null, archCheck: null, activity: null, statusMove: null, comment: null };

function items(): CardThreadItem[] {
  return [
    { ...base, kind: 'STATUS_CHANGED', at: '2026-11-26T01:00:00Z', memberName: '김예준', statusMove: { from: 'TODO', to: 'IN_PROGRESS' } },
    {
      ...base,
      kind: 'SESSION',
      at: '2026-11-26T02:00:00Z',
      memberName: '김예준',
      session: {
        id: 's1', sessionId: 's1', memberName: '김예준', agent: 'claude-code', active: false, summary: '로그인 API',
        lastEventAt: '2026-11-26T02:00:00Z',
        structured: { headline: '로그인 API 뼈대', status: 'done', done: ['컨트롤러'], decisions: ['JWT 대신 세션'], headsUp: [], remaining: ['재발급'] },
      },
    },
    { ...base, kind: 'ARCH_CHECK', at: '2026-11-26T02:01:00Z', memberName: '김예준', archCheck: { result: 'failed', kind: 'n-plus-one', sessionId: 's1' } },
    {
      ...base,
      kind: 'COMMENT',
      at: '2026-11-26T03:00:00Z',
      memberName: '박서연',
      comment: { id: 'c1', memberId: 'm2', memberName: '박서연', body: '@김예준 #3 이랑 겹쳐요\n확인 부탁', createdAt: '2026-11-26T03:00:00Z', editedAt: null, mine: false, mentions: ['김예준'] },
    },
    {
      ...base,
      kind: 'COMMENT',
      at: '2026-11-26T04:00:00Z',
      memberName: '김예준',
      comment: { id: 'c2', memberId: 'm1', memberName: '김예준', body: '네 볼게요', createdAt: '2026-11-26T04:00:00Z', editedAt: null, mine: true, mentions: [] },
    },
  ] as CardThreadItem[];
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('CardThreadPanel', () => {
  it('자동 항목과 댓글을 시간순으로 보이고 #3은 카드 링크', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json({ cardId: 'k', cardNumber: 1, items: items() }));
    render(<CardThreadPanel cardId="k" accessKey="tai_m_x" canWrite members={members} defaultOpen />);
    const region = await screen.findByRole('region', { name: '카드 대화' });
    const rows = Array.from(region.querySelector('ol')!.children) as HTMLElement[];
    expect(rows[0]).toHaveTextContent('할 일 → 진행 중');
    expect(rows[1]).toHaveTextContent('로그인 API 뼈대');
    expect(rows[2]).toHaveTextContent('N+1 검사 실패');
    expect(rows[3]).toHaveTextContent('박서연');
    expect(within(rows[3]).getByRole('link', { name: '#3' })).toHaveAttribute('href', '?tab=board&card=3');
    expect(within(rows[3]).getByText('@김예준')).toBeInTheDocument();
    // 남의 댓글에는 고치기 버튼이 없다
    expect(within(rows[3]).queryByRole('button', { name: '고치기' })).toBeNull();
    expect(within(rows[4]).getByRole('button', { name: '고치기' })).toBeInTheDocument();
    // 세션 요약 펼치기 → 정해진 칸
    fireEvent.click(within(rows[1]).getByRole('button', { name: /결정·알릴 것·남은 일 보기/ }));
    expect(rows[1]).toHaveTextContent('JWT 대신 세션');
  });

  it('PR 리뷰 항목: 누가·상태·본문 앞부분·줄 의견 펼치기·PR 링크, 수정 요청은 눈에 띄게', async () => {
    const reviews = [
      {
        ...base,
        kind: 'REVIEW',
        at: '2026-11-26T05:00:00Z',
        memberName: 'seoyeon',
        review: {
          prNumber: 5, prUrl: 'https://github.com/o/r/pull/5', author: 'seoyeon', bot: false, state: 'CHANGES_REQUESTED',
          body: '토큰 검사를 다시 봐 주세요 ' + '가'.repeat(300), submittedAt: '2026-11-26T05:00:00Z',
          comments: [{ path: 'src/A.java', line: 12, body: 'null 검사 필요', createdAt: '2026-11-26T05:00:00Z' }],
        },
      },
      {
        ...base,
        kind: 'REVIEW',
        at: '2026-11-26T06:00:00Z',
        memberName: 'coderabbitai[bot]',
        review: {
          prNumber: 5, prUrl: null, author: 'coderabbitai[bot]', bot: true, state: 'APPROVED', body: null,
          submittedAt: '2026-11-26T06:00:00Z', comments: [],
        },
      },
    ] as CardThreadItem[];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json({ cardId: 'k', cardNumber: 1, items: reviews }));
    render(<CardThreadPanel cardId="k" accessKey="tai_t_x" canWrite={false} members={members} defaultOpen />);
    const changes = await screen.findByRole('listitem', { name: 'seoyeon의 리뷰 수정 요청' });
    expect(changes.className).toContain('border-signal-check-failed');
    expect(changes).toHaveTextContent('토큰 검사를 다시 봐 주세요');
    expect(changes).toHaveTextContent('…');
    expect(within(changes).getByRole('link', { name: 'PR #5' })).toHaveAttribute('href', 'https://github.com/o/r/pull/5');
    expect(changes).not.toHaveTextContent('null 검사 필요');
    fireEvent.click(within(changes).getByRole('button', { name: /줄 단위 의견 1개/ }));
    expect(changes).toHaveTextContent('src/A.java:12');
    expect(changes).toHaveTextContent('null 검사 필요');
    const bot = screen.getByRole('listitem', { name: 'coderabbitai[bot]의 리뷰 승인' });
    expect(bot).toHaveTextContent('봇');
  });

  it('댓글 쓰기·고치기·지우기를 부른다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.endsWith('/thread')) return json({ cardId: 'k', cardNumber: 1, items: items() });
      if (init?.method === 'DELETE') return json(null, 204);
      return json(items()[4].comment);
    });
    render(<CardThreadPanel cardId="k" accessKey="tai_m_x" canWrite members={members} defaultOpen />);
    await screen.findByText('네 볼게요');

    fireEvent.change(screen.getByLabelText('댓글 쓰기'), { target: { value: '새 댓글\n둘째 줄' } });
    fireEvent.click(screen.getByRole('button', { name: '남기기' }));
    await waitFor(() => {
      const call = fetchMock.mock.calls.find(([u, i]) => String(u) === '/api/cards/k/comments' && i?.method === 'POST');
      expect(JSON.parse(String(call?.[1]?.body))).toEqual({ body: '새 댓글\n둘째 줄' });
    });

    const mine = screen.getByRole('listitem', { name: '김예준의 댓글' });
    fireEvent.click(within(mine).getByRole('button', { name: '고치기' }));
    fireEvent.change(within(mine).getByLabelText('댓글 고치기'), { target: { value: '고친 댓글' } });
    fireEvent.click(within(mine).getByRole('button', { name: '저장' }));
    await waitFor(() =>
      expect(fetchMock.mock.calls.some(([u, i]) => String(u) === '/api/comments/c2' && i?.method === 'PATCH')).toBe(true),
    );

    fireEvent.click(within(screen.getByRole('listitem', { name: '김예준의 댓글' })).getByRole('button', { name: '지우기' }));
    // 지우기는 되돌릴 수 없어 한 번 더 묻는다(ui/02).
    expect(fetchMock.mock.calls.some(([u, i]) => String(u) === '/api/comments/c2' && i?.method === 'DELETE')).toBe(false);
    fireEvent.click(screen.getByRole('button', { name: '지우기 확인' }));
    await waitFor(() =>
      expect(fetchMock.mock.calls.some(([u, i]) => String(u) === '/api/comments/c2' && i?.method === 'DELETE')).toBe(true),
    );
  });

  it('@를 치면 팀원 이름을 고른다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json({ cardId: 'k', cardNumber: 1, items: [] }));
    render(<CardThreadPanel cardId="k" accessKey="tai_m_x" canWrite members={members} defaultOpen />);
    const box = (await screen.findByLabelText('댓글 쓰기')) as HTMLTextAreaElement;
    fireEvent.change(box, { target: { value: '확인 @박', selectionStart: 5 } });
    const list = screen.getByRole('listbox', { name: '부를 팀원' });
    expect(within(list).queryByText('@김예준')).toBeNull();
    fireEvent.click(within(list).getByRole('option', { name: '@박서연' }));
    expect(box.value).toBe('확인 @박서연 ');
    expect(mentionQuery('a @', 3)).toBe('');
    expect(mentionQuery('a@b', 3)).toBeNull();
  });

  it('@전체를 고를 수 있고 본문에서 강조한다(@전체회의는 아님)', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      json({
        cardId: 'k',
        cardNumber: 1,
        items: [
          {
            kind: 'COMMENT',
            at: '2026-11-26T03:00:00Z',
            actor: '박서연',
            comment: { id: 'c9', memberId: 'm2', memberName: '박서연', body: '@전체 배포해요 @전체회의', createdAt: '2026-11-26T03:00:00Z', editedAt: null, mine: false, mentions: [] },
          },
        ],
      }),
    );
    render(<CardThreadPanel cardId="k" accessKey="tai_m_x" canWrite members={members} defaultOpen />);
    expect(await screen.findByText('@전체')).toBeInTheDocument();
    expect(screen.queryByText('@전체회의')).toBeNull();
    const box = (await screen.findByLabelText('댓글 쓰기')) as HTMLTextAreaElement;
    fireEvent.change(box, { target: { value: '@전', selectionStart: 2 } });
    fireEvent.click(within(screen.getByRole('listbox', { name: '부를 팀원' })).getByRole('option', { name: /@전체/ }));
    expect(box.value).toBe('@전체 ');
  });

  it('팀 키는 읽기만 한다', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json({ cardId: 'k', cardNumber: 1, items: items() }));
    render(<CardThreadPanel cardId="k" accessKey="tai_t_x" canWrite={false} members={members} defaultOpen />);
    await screen.findByText('네 볼게요');
    expect(screen.queryByLabelText('댓글 쓰기')).toBeNull();
    expect(screen.queryByRole('button', { name: '고치기' })).toBeNull();
    expect(screen.getByText(/팀 키는 읽기만 해요/)).toBeInTheDocument();
  });
});
