import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { HomeTab } from './HomeTab';
import { Avatar, personColorIndex, initials } from './Avatar';
import type { HomeView, MeResponse } from '@/types';

const NOW = new Date(2026, 11, 1, 11, 42);
const at = (d: number, h: number, m: number) => new Date(2026, 11, d, h, m).toISOString();

const ME: MeResponse = {
  kind: 'MEMBER',
  team: { id: 'team-1', name: '게시판팀', createdAt: '2026-11-24T00:00:00Z' },
  member: { id: 'm-yejun', teamId: 'team-1', name: '김예준', agent: 'claude-code', createdAt: '', keyPrefix: null, keyIssuedAt: null },
};

const TEAM: MeResponse = { kind: 'TEAM', team: ME.team, member: null };

const card12 = { id: 'c12', number: 12, title: 'httpOnly 쿠키 로그인 전환' };
const card15 = { id: 'c15', number: 15, title: '댓글 목록 API' };

function session(over: Record<string, unknown>) {
  return {
    id: 's',
    sessionId: 'sid',
    memberId: 'm-seoyeon',
    memberName: '박서연',
    agent: 'codex',
    startedAt: at(1, 10, 0),
    endedAt: at(1, 11, 11),
    closed: true,
    lastEventAt: at(1, 11, 11),
    promptCount: 3,
    toolCount: 10,
    testsPassed: 6,
    testsFailed: 0,
    lastTestResult: 'passed',
    summary: null,
    summaryAt: null,
    changedFiles: ['V26__post_search_index.sql', 'a.java', 'b.java', 'c.java'],
    structured: null,
    cardId: null,
    commit: null,
    ...over,
  };
}

function fullHome(): HomeView {
  return {
    viewer: { kind: 'MEMBER', memberId: 'm-yejun', memberName: '김예준' },
    memberCount: 3,
    workingCount: 2,
    people: [
      { memberId: 'm-yejun', name: '김예준', working: true, kind: 'AI_SESSION', agent: 'claude-code', source: null, card: card12, file: 'config/SecurityConfig.java', filePlanned: false, fileCount: 2, overlap: true, lastActiveAt: at(1, 11, 40) },
      { memberId: 'm-harin', name: '최하린', working: true, kind: 'HUMAN_WORK', agent: null, source: 'ide', card: null, file: 'config/SecurityConfig.java', filePlanned: false, fileCount: 1, overlap: true, lastActiveAt: at(1, 11, 39) },
      { memberId: 'm-seoyeon', name: '박서연', working: false, kind: null, agent: null, source: null, card: null, file: null, filePlanned: false, fileCount: 0, overlap: false, lastActiveAt: at(1, 11, 11) },
    ],
    overlaps: [
      {
        path: 'config/SecurityConfig.java',
        planned: false,
        mine: true,
        workers: [
          { memberId: 'm-yejun', memberName: '김예준', kind: 'AI_SESSION', agent: 'claude-code', card: card12, planned: false, lastActiveAt: at(1, 11, 40) },
          { memberId: 'm-harin', memberName: '최하린', kind: 'HUMAN_WORK', agent: null, card: null, planned: false, lastActiveAt: at(1, 11, 39) },
        ],
      },
    ],
    inbox: [
      { kind: 'MENTION', key: 'mention:1', at: at(1, 11, 17), fromName: '최하린', card: card15, text: '로그인 응답 DTO 필드명 그대로 가나요?', versionId: null, versionNo: 0, suspicious: false, remainingCount: 0 },
      { kind: 'RULE_APPROVAL', key: null, at: at(1, 10, 0), fromName: '박서연', card: null, text: '.teamai/standards.md', versionId: 'v1', versionNo: 3, suspicious: false, remainingCount: 0 },
      { kind: 'HANDOFF', key: 'handoff:c9:1', at: at(0, 23, 12), fromName: '이도윤', card: { id: 'c9', number: 9, title: '게시글 목록 N+1 고치기' }, text: '게시글 목록 N+1 고치기', versionId: null, versionNo: 0, suspicious: false, remainingCount: 2 },
    ],
    myCards: [
      {
        id: 'c12',
        number: 12,
        title: 'httpOnly 쿠키 로그인 전환',
        status: 'IN_PROGRESS',
        overlap: true,
        lastSession: { text: '쿠키 발급·만료 필터 구현', memberName: '김예준', agent: 'claude-code', human: false, active: false, at: at(1, 9, 0) },
        next: {
          reviewTodos: [
            { kind: 'CHANGES_REQUESTED', prNumber: 14, author: 'coderabbit[bot]', bot: true, path: null, line: null, body: '만료 테스트 추가', at: at(1, 8, 0) },
            { kind: 'LINE', prNumber: 14, author: 'coderabbit[bot]', bot: true, path: 'A.java', line: 3, body: '이름', at: at(1, 8, 0) },
          ],
          comments: [{ memberName: '박서연', createdAt: at(1, 9, 30), body: '세션 만료 30분으로 통일' }],
          handoff: null,
          overlaps: [{ path: 'config/SecurityConfig.java', withMemberName: '최하린', withKind: 'HUMAN_WORK' }],
        },
      },
      {
        id: 'c16', number: 16, title: '기록 검색 API', status: 'TODO', overlap: false, lastSession: null,
        next: { reviewTodos: [], comments: [], handoff: null, overlaps: [] },
      },
    ],
    records: [
      { session: session({ id: 'r1', structured: { headline: '게시글 검색 페이징 인덱스 추가', status: 'done', done: ['Flyway V26 복합 인덱스'], decisions: [], headsUp: ['서버를 다시 켜면 V26이 적용돼요'], remaining: [] }, cardId: 'c14' }), card: { id: 'c14', number: 14, title: '검색' } },
      { session: session({ id: 'r2', memberId: 'm-harin', memberName: '최하린', agent: 'human', lastEventAt: at(1, 10, 40), commit: { hash: 'a1c9e02', message: 'fix: 댓글 길이 검증', branch: null }, changedFiles: ['CommentController.java'] }), card: null },
      { session: session({ id: 'r3', memberId: 'm-doyun', memberName: '이도윤', agent: 'antigravity', lastEventAt: at(1, 9, 32), lastTestResult: 'failed', testsFailed: 1, summary: '웹훅 재시도 적용 중 계층 규칙 위반' }), card: null },
      { session: session({ id: 'r4', memberId: 'm-yejun', memberName: '김예준', agent: 'claude-code', lastEventAt: at(0, 18, 5), summary: '팀원 내보내기와 V25' }), card: null },
    ],
  };
}

function mockFetch(home: unknown, onRequest?: (url: string, init?: RequestInit) => Response | undefined) {
  return vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const url = String(input);
    const custom = onRequest?.(url, init);
    if (custom) return custom;
    if (url === '/api/teams/team-1/home') {
      return new Response(JSON.stringify(home), { status: 200, headers: { 'Content-Type': 'application/json' } });
    }
    return new Response(JSON.stringify({}), { status: 200, headers: { 'Content-Type': 'application/json' } });
  });
}

function renderHome(me: MeResponse = ME, props: Partial<Parameters<typeof HomeTab>[0]> = {}) {
  const handlers = {
    onOpenCard: vi.fn(),
    onOpenRule: vi.fn(),
    onOpenTimeline: vi.fn(),
    onOpenBoard: vi.fn(),
    onOpenWorkingNow: vi.fn(),
  };
  render(<HomeTab me={me} accessKey="" members={[]} now={() => NOW} {...handlers} {...props} />);
  return handlers;
}

describe('홈(오늘) 화면', () => {
  afterEach(() => vi.restoreAllMocks());

  it('인사 줄에 확인할 것 수와 날짜·작업 중 인원을 보인다', async () => {
    mockFetch(fullHome());
    renderHome();
    // 나에게 온 것 3 + 내 겹침 1
    expect(await screen.findByRole('heading', { level: 1, name: '김예준 님, 확인할 게 4개 있어요' })).toBeInTheDocument();
    expect(screen.getByText('12/01 (화) 11:42')).toBeInTheDocument();
    expect(screen.getByText(/팀원 3명 중 2명 작업 중/)).toBeInTheDocument();
  });

  it('팀 키로 보면 팀 전체 기준 문구와 내 카드 안내를 보인다', async () => {
    mockFetch({ ...fullHome(), viewer: { kind: 'TEAM', memberId: null, memberName: null }, myCards: [], inbox: [] });
    renderHome(TEAM);
    expect(await screen.findByRole('heading', { level: 1, name: '팀 전체, 확인할 게 1개 있어요' })).toBeInTheDocument();
    expect(screen.getByText(/팀 키로 볼 때는 내 카드가 없어요/)).toBeInTheDocument();
    // 팀 키는 카드 대화에 쓸 수 없어 겹침 버튼이 없다.
    expect(screen.queryByRole('button', { name: '알고 진행' })).toBeNull();
  });

  it('지금 작업 중 스트립에 사람마다 아바타·도구·카드·파일·시간을 보인다', async () => {
    mockFetch(fullHome());
    renderHome();
    const strip = await screen.findByRole('list', { name: '팀원별 지금 작업' });
    // 사람 칸의 이름은 이름 글자를 가리키고(aria-labelledby), 상태·카드·파일은 칸 안 글자로 읽힌다.
    const yejun = within(strip).getByRole('listitem', { name: '김예준' });
    expect(yejun).not.toHaveAttribute('aria-label');
    expect(within(yejun).getByText('AI 세션')).toBeInTheDocument();
    // 팀원이 어떤 AI를 쓰는지는 보여 주지 않는다.
    expect(within(yejun).queryByText('Claude Code')).toBeNull();
    expect(within(yejun).getByText('#12')).toBeInTheDocument();
    expect(within(yejun).getByText('SecurityConfig.java')).toBeInTheDocument();
    expect(within(yejun).getByText('+1')).toBeInTheDocument();
    expect(within(yejun).getByText('AI 세션')).toBeInTheDocument();
    const harin = within(strip).getByRole('listitem', { name: '최하린' });
    expect(within(harin).getByText('IntelliJ · AI 안 씀')).toBeInTheDocument();
    const seoyeon = within(strip).getByRole('listitem', { name: '박서연' });
    expect(within(seoyeon).getByText('쉬는 중')).toBeInTheDocument();
    expect(within(seoyeon).getByText('지금 여는 파일 없음')).toBeInTheDocument();
  });

  it('키트가 옛 버전인 팀원 칸에만 작은 키트 갱신 필요 표시가 붙는다(ops/01)', async () => {
    const home = fullHome();
    home.people = home.people.map((p) => (p.memberId === 'm-seoyeon' ? { ...p, kitOutdated: true } : p));
    mockFetch(home);
    renderHome();
    const strip = await screen.findByRole('list', { name: '팀원별 지금 작업' });
    expect(within(within(strip).getByRole('listitem', { name: '박서연' })).getByText('키트 갱신 필요')).toBeInTheDocument();
    expect(within(within(strip).getByRole('listitem', { name: '김예준' })).queryByText('키트 갱신 필요')).toBeNull();
  });

  it('카드 대화에 알리기는 보낼 문장을 먼저 보여 주고, 취소하면 아무것도 보내지 않는다', async () => {
    const fetchSpy = mockFetch(fullHome());
    renderHome();
    const [line] = await screen.findAllByTestId('overlap-line');
    const notify = within(line).getByRole('button', { name: '#12 대화에 알리기' });
    fireEvent.click(notify);
    expect(notify).toHaveAttribute('aria-expanded', 'true');
    const box = screen.getByLabelText('#12 카드 대화에 이렇게 보내요');
    expect(box).toHaveValue('@최하린 config/SecurityConfig.java 파일을 같이 고치고 있어요. 순서를 맞춰요.');
    fireEvent.click(screen.getByRole('button', { name: '취소' }));
    expect(screen.queryByLabelText('#12 카드 대화에 이렇게 보내요')).toBeNull();
    expect(fetchSpy.mock.calls.some(([u]) => String(u).includes('/comments'))).toBe(false);
  });

  it('겹침은 스트립 위 한 줄에만 모이고, 카드 대화에 알리기와 알고 진행을 고른다', async () => {
    let continued: string | null = null;
    let comment: { url: string; body: string } | null = null;
    mockFetch(fullHome(), (url, init) => {
      if (url === '/api/cards/c12/comments') {
        comment = { url, body: JSON.parse(String(init?.body)).body };
        return new Response(JSON.stringify({ id: 'x' }), { status: 201 });
      }
      if (url === '/api/teams/team-1/home/overlaps/continue') {
        continued = JSON.parse(String(init?.body)).path;
        return new Response(JSON.stringify({ recorded: 1 }), { status: 200 });
      }
      return undefined;
    });
    renderHome();
    const lines = await screen.findAllByTestId('overlap-line');
    expect(lines).toHaveLength(1);
    expect(within(lines[0]).getByText('config/SecurityConfig.java')).toBeInTheDocument();
    expect(within(lines[0]).getByText('김예준(#12, AI 세션) · 최하린(직접 작업)')).toBeInTheDocument();

    fireEvent.click(within(lines[0]).getByRole('button', { name: '#12 대화에 알리기' }));
    // 미리 보기에서 문장을 고친 뒤 보낸다. 보내기 전에는 아무것도 쓰지 않는다.
    expect(comment).toBeNull();
    fireEvent.change(screen.getByLabelText('#12 카드 대화에 이렇게 보내요'), {
      target: { value: '@최하린 SecurityConfig 먼저 끝낼게요' },
    });
    fireEvent.click(screen.getByRole('button', { name: '보내기' }));
    await waitFor(() => expect(comment).not.toBeNull());
    expect(comment!.body).toBe('@최하린 SecurityConfig 먼저 끝낼게요');
    expect(await screen.findByText('#12 카드 대화에 알렸어요.')).toBeInTheDocument();
    expect(screen.queryByLabelText('#12 카드 대화에 이렇게 보내요')).toBeNull();

    fireEvent.click(within(lines[0]).getByRole('button', { name: '알고 진행' }));
    await waitFor(() => expect(continued).toBe('config/SecurityConfig.java'));
  });

  it('나에게 온 것은 줄마다 버튼 하나이고, 받기를 누르면 처리 표시 뒤 카드로 간다', async () => {
    let done: string | null = null;
    mockFetch(fullHome(), (url, init) => {
      if (url === '/api/teams/team-1/home/done') {
        done = JSON.parse(String(init?.body)).key;
        return new Response(null, { status: 204 });
      }
      return undefined;
    });
    const h = renderHome();
    const inbox = await screen.findByRole('region', { name: /나에게 온 것/ });
    const rows = within(inbox).getAllByRole('listitem');
    expect(rows).toHaveLength(3);
    rows.forEach((row) => expect(within(row).getAllByRole('button')).toHaveLength(1));

    fireEvent.click(within(inbox).getByRole('button', { name: '답장' }));
    expect(h.onOpenCard).toHaveBeenCalledWith(15);
    fireEvent.click(within(inbox).getByRole('button', { name: '보고 승인' }));
    expect(h.onOpenRule).toHaveBeenCalledWith('.teamai/standards.md');
    fireEvent.click(within(inbox).getByRole('button', { name: '받기' }));
    await waitFor(() => expect(h.onOpenCard).toHaveBeenCalledWith(9));
    expect(done).toBe('handoff:c9:1');
    expect(within(inbox).getAllByRole('listitem')).toHaveLength(2);
  });

  it('내 카드에 마지막 세션과 다음 AI 세션에 자동으로 넘어갈 것을 보인다', async () => {
    mockFetch(fullHome());
    renderHome();
    const mine = await screen.findByRole('region', { name: /내 카드/ });
    expect(within(mine).getByText('쿠키 발급·만료 필터 구현')).toBeInTheDocument();
    expect(within(mine).getByText(/다음 AI 세션에 자동으로 넘어갈 것/)).toBeInTheDocument();
    expect(within(mine).getByText(/PR #14 리뷰의 고칠 것 2개/)).toBeInTheDocument();
    expect(within(mine).getByText(/카드 대화 1개: "세션 만료 30분으로 통일"/)).toBeInTheDocument();
    const overlapNote = within(mine).getByText(/작업 전 겹침 경고/).closest('li')!;
    expect(overlapNote.textContent).toContain('최하린이 SecurityConfig.java를 고치는 중');
    expect(overlapNote.textContent).not.toContain('(가)');
    expect(within(mine).getByText('아직 세션 없음')).toBeInTheDocument();
  });

  it('비어 있으면 구역마다 빈 화면 안내를 보인다', async () => {
    mockFetch({ viewer: { kind: 'MEMBER', memberId: 'm-yejun', memberName: '김예준' }, memberCount: 1, workingCount: 0, people: [], overlaps: [], inbox: [], myCards: [], records: [] });
    renderHome();
    expect(await screen.findByRole('heading', { level: 1, name: '김예준 님, 지금 확인할 게 없어요' })).toBeInTheDocument();
    expect(screen.getByText(/나에게 온 것이 없어요/)).toBeInTheDocument();
    expect(screen.getByText(/맡은 진행 중·할 일 카드가 없어요/)).toBeInTheDocument();
    expect(screen.getByText(/아직 팀 기록이 없어요/)).toBeInTheDocument();
    expect(screen.getByText(/아직 팀원이 없어요/)).toBeInTheDocument();
    expect(screen.queryByTestId('overlap-line')).toBeNull();
  });

  it('팀 기록은 날짜별로 묶이고 거르기와 펼치기가 된다', async () => {
    const h = (() => {
      mockFetch(fullHome());
      return renderHome();
    })();
    const records = await screen.findByRole('region', { name: '팀 기록' });
    expect(within(records).getByText('오늘')).toBeInTheDocument();
    expect(within(records).getByText('어제')).toBeInTheDocument();

    const row = within(records).getByRole('button', { name: /게시글 검색 페이징 인덱스 추가/ });
    expect(row).toHaveAttribute('aria-expanded', 'false');
    fireEvent.click(row);
    expect(row).toHaveAttribute('aria-expanded', 'true');
    expect(within(records).getByText('서버를 다시 켜면 V26이 적용돼요')).toBeInTheDocument();

    fireEvent.click(within(records).getByRole('button', { name: '직접 작업' }));
    expect(within(records).getByRole('button', { name: '직접 작업' })).toHaveAttribute('aria-pressed', 'true');
    expect(within(records).getByText('fix: 댓글 길이 검증')).toBeInTheDocument();
    expect(within(records).queryByText(/게시글 검색 페이징/)).toBeNull();

    fireEvent.click(within(records).getByRole('button', { name: '실패·막힘' }));
    expect(within(records).getByText('웹훅 재시도 적용 중 계층 규칙 위반')).toBeInTheDocument();
    expect(within(records).queryByText('fix: 댓글 길이 검증')).toBeNull();

    fireEvent.click(within(records).getByRole('button', { name: '팀 기록에서 더 보기' }));
    expect(h.onOpenTimeline).toHaveBeenCalled();
  });

  it('세션이 안 닫혔어도 요약이 완료면 팀 기록 화면처럼 완료로 보인다', async () => {
    const home = fullHome();
    const structured = { headline: '이슈 정리', status: 'done', done: [], decisions: [], headsUp: [], remaining: [] };
    mockFetch({ ...home, records: [{ ...home.records[0], session: session({ closed: false, structured }) }] } as HomeView);
    renderHome();
    const records = await screen.findByRole('region', { name: '팀 기록' });
    expect(within(records).getByText('완료')).toBeInTheDocument();
    expect(within(records).queryByText('진행 중')).toBeNull();
    expect(within(records).queryByText(/Codex/)).toBeNull();
  });

  it('팀 기록 줄의 상태는 좁은 화면에서도 아이콘과 낭독용 글자로 남는다', async () => {
    mockFetch(fullHome());
    renderHome();
    const records = await screen.findByRole('region', { name: '팀 기록' });
    const failed = within(records).getByRole('button', { name: /웹훅 재시도 적용 중 계층 규칙 위반/ });
    // 줄의 이름(낭독)에 상태 글자가 들어 있고, 그 글자는 좁은 화면에서 sr-only, 넓은 화면에서 보인다.
    expect(failed).toHaveAccessibleName(/테스트 실패/);
    const label = within(failed).getByText('테스트 실패');
    expect(label).toHaveClass('sr-only', 'sm:not-sr-only');
    expect(label.closest('[data-tone]')).toHaveAttribute('data-tone', 'fail');
    expect(label.closest('[data-tone]')?.querySelector('svg')).not.toBeNull();
    expect(label.closest('.hidden')).toBeNull();
  });

  it('홈의 메타 글자는 12px(text-sm)이고 11px(text-xs)은 배지·숫자에만 쓴다', async () => {
    mockFetch(fullHome());
    const { container } = render(
      <HomeTab me={ME} accessKey="" members={[]} now={() => NOW} onOpenCard={vi.fn()} onOpenRule={vi.fn()}
        onOpenTimeline={vi.fn()} onOpenBoard={vi.fn()} onOpenWorkingNow={vi.fn()} />,
    );
    await screen.findByRole('region', { name: '팀 기록' });
    for (const text of ['처리하면 사라져요', '계획판에서 보기', '오늘', 'AI 세션']) {
      const el = screen.getAllByText(text)[0];
      expect(el.closest('.text-xs')).toBeNull();
    }
    expect(screen.getAllByText(/다음 AI 세션에 자동으로 넘어갈 것/)[0].closest('.text-xs')).toBeNull();
    // 11px이 남은 곳은 배지(신호 data-tone, 카드 상태 data-status)·도구 칩·숫자·큰 아바타 글자뿐이다.
    const xs = [...container.querySelectorAll('.text-xs')];
    const notBadge = xs.filter(
      (el) =>
        !el.hasAttribute('data-tone') &&
        !el.hasAttribute('data-status') &&
        !el.hasAttribute('data-person-color') &&
        !el.classList.contains('font-mono') &&
        !el.classList.contains('rounded-sm'),
    );
    expect(notBadge.map((el) => el.textContent)).toEqual([]);
  });

  it('받기는 몇 초 동안 되돌릴 수 있고, 되돌리면 서버 취소 API를 부른다(ui/02)', async () => {
    const undone: string[] = [];
    mockFetch(fullHome(), (url, init) => {
      if (url === '/api/teams/team-1/home/done') return new Response(null, { status: 204 });
      if (url === '/api/teams/team-1/home/done/undo') {
        undone.push(JSON.parse(String(init?.body)).key);
        return new Response(null, { status: 204 });
      }
      return undefined;
    });
    renderHome();
    const inbox = await screen.findByRole('region', { name: /나에게 온 것/ });
    fireEvent.click(within(inbox).getByRole('button', { name: '받기' }));
    const toast = await screen.findByText('#9 인수인계를 받았어요.');
    fireEvent.click(within(toast.closest('[role="status"]') as HTMLElement).getByRole('button', { name: '되돌리기' }));
    await waitFor(() => expect(undone).toEqual(['handoff:c9:1']));
    expect(await screen.findByText('되돌렸어요.')).toBeInTheDocument();
  });

  it('알고 진행은 되돌리기 알림을 띄우고, 되돌리면 받은 기록 아이디로 취소한다(ui/02)', async () => {
    let undoBody: unknown = null;
    mockFetch(fullHome(), (url, init) => {
      if (url === '/api/teams/team-1/home/overlaps/continue') {
        return new Response(JSON.stringify({ recorded: 2, undoIds: ['a1', 'a2'] }), { status: 200 });
      }
      if (url === '/api/teams/team-1/home/overlaps/continue/undo') {
        undoBody = JSON.parse(String(init?.body));
        return new Response(null, { status: 204 });
      }
      return undefined;
    });
    const onUndoable = vi.fn();
    renderHome(ME, { onUndoable });
    const [line] = await screen.findAllByTestId('overlap-line');
    fireEvent.click(within(line).getByRole('button', { name: '알고 진행' }));
    await waitFor(() => expect(onUndoable).toHaveBeenCalledTimes(1));
    expect(onUndoable.mock.calls[0][0].message).toBe('알고 진행한다고 카드 활동에 남겼어요.');
    await onUndoable.mock.calls[0][0].undo();
    expect(undoBody).toEqual({ undoIds: ['a1', 'a2'] });
  });

  it('되돌릴 시간이 지났으면 서버가 준 문구를 보인다', async () => {
    mockFetch(fullHome(), (url) => {
      if (url === '/api/teams/team-1/home/done') return new Response(null, { status: 204 });
      if (url === '/api/teams/team-1/home/done/undo') {
        return new Response(JSON.stringify({ error: '되돌릴 수 있는 시간이 지났어요.' }), { status: 409 });
      }
      return undefined;
    });
    renderHome();
    const inbox = await screen.findByRole('region', { name: /나에게 온 것/ });
    fireEvent.click(within(inbox).getByRole('button', { name: '받기' }));
    fireEvent.click(await screen.findByRole('button', { name: '되돌리기' }));
    expect(await screen.findByText('되돌릴 수 있는 시간이 지났어요.')).toBeInTheDocument();
  });

  it('좁은 화면에서는 나에게 온 것이 지금 작업 중보다 먼저 오고, 팀원 스트립은 가로로 넘긴다', async () => {
    mockFetch(fullHome());
    renderHome();
    const layout = await screen.findByTestId('home-layout');
    const inbox = within(layout).getByRole('region', { name: /나에게 온 것/ });
    const live = within(layout).getByRole('region', { name: /지금 작업 중/ });
    // 640px 미만 순서: order-1(나에게 온 것) → order-2(지금 작업 중). 넓은 화면은 sm:order로 시안 C 순서.
    expect(inbox.parentElement).toHaveClass('order-1', 'sm:order-2');
    expect(live.parentElement).toHaveClass('order-2', 'sm:order-1');
    const strip = within(live).getByRole('list', { name: '팀원별 지금 작업' });
    expect(strip).toHaveClass('overflow-x-auto', 'sm:grid');
    expect(strip).toHaveAttribute('tabindex', '0');
  });

  it('나간 팀원의 지난 기록과 인수인계에는 나간 팀원 표시가 붙는다', async () => {
    mockFetch(fullHome());
    const members = [
      { id: 'm-doyun', teamId: 'team-1', name: '이도윤', agent: 'antigravity', createdAt: '', keyPrefix: null, keyIssuedAt: null, removedAt: '2026-11-30T00:00:00Z' },
    ];
    renderHome(ME, { members });
    const records = await screen.findByRole('region', { name: /팀 기록/ });
    expect(within(records).getByText(/이도윤\(나간 팀원\)/)).toBeInTheDocument();
    const inbox = screen.getByRole('region', { name: /나에게 온 것/ });
    expect(within(inbox).getByText('나간 팀원')).toBeInTheDocument();
  });
});

describe('사람별 색', () => {
  it('같은 이름은 늘 같은 색 번호(1~8)이고 글자는 끝 두 글자다', () => {
    // '김예준' 코드 합 = 44608 + 50696 + 51456 = 146760, 146760 % 8 = 0 → 1번
    expect(personColorIndex('김예준')).toBe(1);
    expect(personColorIndex('김예준')).toBe(personColorIndex('김예준'));
    expect(personColorIndex('AB')).toBe(4); // 65 + 66 = 131, 131 % 8 = 3 → 4번
    expect(initials('김예준')).toBe('예준');
    expect(initials('서준')).toBe('서준');
  });

  it('작은 아바타 글자는 10px 토큰(text-2xs)을 쓴다', () => {
    render(<Avatar name="최하린" size="sm" />);
    const css = readFileSync(resolve(__dirname, '../index.css'), 'utf8');
    expect(css).toContain('--text-2xs: 0.625rem;');
    expect(screen.getByText('하린')).toHaveClass('text-2xs');
  });
});
