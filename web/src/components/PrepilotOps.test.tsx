import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { chooseOption } from '../test/select';
import { ApiError } from '../api';
import { AuditLogTab } from './AuditLogTab';
import { ConnectScreen } from './ConnectScreen';
import { MemberConnectionList } from './MemberConnectionList';
import { TeamDataCard } from './TeamDataCard';
import { TeamManagementTab } from './TeamManagementTab';
import type { AuditEntry, MeResponse, MemberInfo } from '../types';

function json(body: unknown, status = 200) {
  return new Response(body === null ? '' : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

const team = { id: 't1', name: '게시판팀', createdAt: '2026-12-01T00:00:00Z' };
const TEAM: MeResponse = { kind: 'TEAM', team, member: null, latestKitVersion: '2026.12.01' };

const fresh: MemberInfo = {
  id: 'm1', teamId: 't1', name: '김예준', agent: 'claude-code', createdAt: '2026-12-01T00:00:00Z',
  keyPrefix: 'tai_m_ab', keyIssuedAt: '2026-12-01T00:00:00Z', kitVersion: '2026.12.01', kitOutdated: false,
};
const old: MemberInfo = {
  id: 'm2', teamId: 't1', name: '박서연', agent: 'codex', createdAt: '2026-12-01T00:00:00Z',
  keyPrefix: 'tai_m_cd', keyIssuedAt: '2026-12-01T00:00:00Z', kitVersion: '2026.11.20', kitOutdated: true,
};

const NO_POLICY = { promptRetentionDays: null, deletionScheduledAt: null, deleteAfter: null };

beforeEach(() => {
  // jsdom에는 blob 주소가 없다.
  URL.createObjectURL = vi.fn(() => 'blob:x');
  URL.revokeObjectURL = vi.fn();
  // 파일 받기 링크 누르기는 jsdom이 이동으로 다루므로 막는다.
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('키트 갱신 필요 표시 (ops/01)', () => {
  it('설정 팀원 목록에서 옛 키트 팀원 이름 옆에만 보인다', () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json(NO_POLICY));
    render(<TeamManagementTab me={TEAM} accessKey="" members={[fresh, old]} onMembersChanged={async () => {}} onSwitchKey={async () => {}} />);
    const rows = screen.getAllByRole('row');
    const oldRow = rows.find((r) => r.textContent?.includes('박서연'))!;
    const freshRow = rows.find((r) => r.textContent?.includes('김예준'))!;
    expect(within(oldRow).getByText('키트 갱신 필요')).toBeInTheDocument();
    expect(within(freshRow).queryByText('키트 갱신 필요')).toBeNull();
  });

  it('기록 연결 확인의 팀원별 연결 상태에도 키트 버전과 갱신 필요 표시가 붙는다(ui/02 목록과 이음)', async () => {
    const recent = new Date(Date.now() - 5 * 60 * 1000).toISOString();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      json([
        { memberId: 'm1', diagnosticAt: null, gitAt: recent, intellijAt: null, aiAt: recent, unknownAt: null },
        { memberId: 'm2', diagnosticAt: null, gitAt: recent, intellijAt: null, aiAt: recent, unknownAt: null },
      ]),
    );
    render(<MemberConnectionList teamId="t1" members={[fresh, old]} />);
    const list = screen.getByRole('region', { name: '팀원별 연결 상태' });
    const rows = await within(list).findAllByRole('listitem');
    expect(within(rows[1]).getByText('키트 갱신 필요')).toBeInTheDocument();
    expect(rows[1].textContent).toContain('키트 2026.11.20');
    expect(within(rows[0]).queryByText('키트 갱신 필요')).toBeNull();
    expect(rows[0].textContent).toContain('키트 2026.12.01');
  });

  it('발급 화면에서 키 파일을 받으면 감사 기록용 알림을 보낸다(키 값은 보내지 않음)', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.endsWith('/members/m1/keys')) {
        return json({ memberId: 'm1', memberName: '김예준', key: 'tai_m_test_only_not_real', issuedAt: '2026-12-02T00:00:00Z' }, 201);
      }
      if (url.endsWith('/key-file-downloaded')) return new Response(null, { status: 204 });
      return json(NO_POLICY);
    });
    // 키가 있는 팀원의 재발급은 먼저 묻는다(ui/02).
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    render(<TeamManagementTab me={TEAM} accessKey="" members={[fresh]} onMembersChanged={async () => {}} onSwitchKey={async () => {}} />);
    fireEvent.click(screen.getByRole('button', { name: '키 재발급' }));
    fireEvent.click(await screen.findByRole('button', { name: '키 파일 받기' }));
    await waitFor(() =>
      expect(fetchMock.mock.calls.some(([u]) => String(u) === '/api/teams/t1/members/m1/key-file-downloaded')).toBe(true),
    );
    const call = fetchMock.mock.calls.find(([u]) => String(u).endsWith('/key-file-downloaded'))!;
    expect(call[1]?.method).toBe('POST');
    expect(call[1]?.body ?? '').not.toContain('tai_m_');
  });
});

describe('감사 기록 화면 (ops/01)', () => {
  const entries: AuditEntry[] = [
    { id: 'a1', at: '2026-12-02T01:00:00Z', actorKind: 'TEAM', actorName: null, action: 'KEY_ISSUED', target: '김예준', detail: null, ipPrefix: '203.0.113' },
    { id: 'a2', at: '2026-12-01T23:00:00Z', actorKind: 'MEMBER', actorName: '박서연', action: 'SHARE_PROMPTS_CHANGED', target: '박서연', detail: '원문 공유 켬', ipPrefix: null },
  ];

  it('최근 순으로 누가·무엇을·대상·IP 앞부분을 보이고, 종류로 거른다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) =>
      String(input).includes('action=KEY_ISSUED') ? json([entries[0]]) : json(entries),
    );
    render(<AuditLogTab me={TEAM} accessKey="" />);
    const list = await screen.findByRole('list', { name: '감사 기록 목록' });
    const items = within(list).getAllByRole('listitem');
    expect(items).toHaveLength(2);
    expect(items[0]).toHaveTextContent('개인 키 발급');
    expect(items[0]).toHaveTextContent('김예준');
    expect(items[0]).toHaveTextContent('누가: 팀 키');
    expect(items[0]).toHaveTextContent('203.0.113');
    expect(items[1]).toHaveTextContent('원문 공유 바꿈');
    expect(items[1]).toHaveTextContent('누가: 박서연');

    await chooseOption(screen.getByRole('combobox', { name: '종류' }), '개인 키 발급');
    await waitFor(() => expect(within(screen.getByRole('list', { name: '감사 기록 목록' })).getAllByRole('listitem')).toHaveLength(1));
    expect(fetchMock.mock.calls.some(([u]) => String(u) === '/api/teams/t1/audit?action=KEY_ISSUED')).toBe(true);
  });

  it('개인 키로 들어오면 읽지 않고 팀 키 안내만 보인다', () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch');
    const member: MeResponse = { kind: 'MEMBER', team, member: fresh };
    render(<AuditLogTab me={member} accessKey="" />);
    expect(screen.getByText(/팀 키로 들어왔을 때만/)).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });
});

describe('데이터 보관과 삭제 (ops/01)', () => {
  it('팀 데이터 내려받기 단추는 zip을 받는다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) =>
      String(input).endsWith('/export')
        ? new Response(new Blob(['zip']), {
            status: 200,
            headers: { 'Content-Type': 'application/zip', 'Content-Disposition': 'attachment; filename="teamai-export-2026-12-02.zip"' },
          })
        : json(NO_POLICY),
    );
    render(<TeamDataCard team={team} accessKey="" />);
    fireEvent.click(screen.getByRole('button', { name: '팀 데이터 내려받기(zip)' }));
    expect(await screen.findByText(/zip을 내려받았어요/)).toBeInTheDocument();
    expect(fetchMock.mock.calls.some(([u]) => String(u) === '/api/teams/t1/export')).toBe(true);
    expect(HTMLAnchorElement.prototype.click).toHaveBeenCalled();
  });

  it('원문 보존 기간을 고르고 저장한다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) =>
      init?.method === 'PUT' ? json({ ...NO_POLICY, promptRetentionDays: 90 }) : json(NO_POLICY),
    );
    render(<TeamDataCard team={team} accessKey="" />);
    const select = await screen.findByRole('combobox', { name: '원문 보존 기간' });
    await waitFor(() => expect(screen.getByRole('button', { name: '저장' })).toBeDisabled());
    await chooseOption(select, '90일');
    fireEvent.click(screen.getByRole('button', { name: '저장' }));
    expect(await screen.findByText(/90일 동안 보관해요/)).toBeInTheDocument();
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT')!;
    expect(String(put[0])).toBe('/api/teams/t1/data-policy');
    expect(JSON.parse(String(put[1]?.body))).toEqual({ promptRetentionDays: 90 });
  });

  it('기록 초기화는 팀 이름을 그대로 넣어야 단추가 켜지고, 팀원과 키는 남는다고 알린다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) =>
      init?.method === 'POST' ? new Response(null, { status: 204 }) : json(NO_POLICY),
    );
    render(<TeamDataCard team={team} accessKey="" />);
    fireEvent.click(screen.getByRole('button', { name: '기록 초기화…' }));
    const submit = screen.getByRole('button', { name: '기록 모두 지우기' });
    expect(submit).toBeDisabled();
    fireEvent.change(screen.getByLabelText(/팀 이름 게시판팀을 그대로 입력/), { target: { value: '게시판팀' } });
    expect(submit).toBeEnabled();
    fireEvent.click(submit);

    expect(await screen.findByText(/팀원과 키, 설정은 그대로예요/)).toBeInTheDocument();
    const post = fetchMock.mock.calls.find(([, init]) => init?.method === 'POST')!;
    expect(String(post[0])).toBe('/api/teams/t1/records-reset');
    expect(JSON.parse(String(post[1]?.body))).toEqual({ confirmName: '게시판팀' });
  });

  it('팀 삭제는 팀 이름을 그대로 넣어야 단추가 켜지고, 삭제 예정이 되면 되살리는 방법을 알린다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (_input, init) =>
      init?.method === 'POST'
        ? json({ promptRetentionDays: null, deletionScheduledAt: '2026-12-02T00:00:00Z', deleteAfter: '2027-01-01T00:00:00Z' })
        : json(NO_POLICY),
    );
    render(<TeamDataCard team={team} accessKey="" />);
    fireEvent.click(screen.getByRole('button', { name: '팀 삭제…' }));
    const submit = screen.getByRole('button', { name: '삭제 예정으로 두기' });
    expect(submit).toBeDisabled();
    const input = screen.getByLabelText(/팀 이름 게시판팀을 그대로 입력/);
    fireEvent.change(input, { target: { value: '게시판' } });
    expect(submit).toBeDisabled();
    fireEvent.change(input, { target: { value: '게시판팀' } });
    expect(submit).toBeEnabled();
    fireEvent.click(submit);

    const status = await screen.findByRole('status');
    expect(status).toHaveTextContent('삭제 예정');
    expect(status).toHaveTextContent('팀 키를 넣으면 되살릴 수 있어요');
    const post = fetchMock.mock.calls.find(([, init]) => init?.method === 'POST')!;
    expect(String(post[0])).toBe('/api/teams/t1/deletion');
    expect(JSON.parse(String(post[1]?.body))).toEqual({ confirmName: '게시판팀' });
  });

  it('삭제 예정 팀의 팀 키로 들어오면 되살리기 단추가 보이고, 누르면 되살린 뒤 들어간다', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json(team));
    const onConnect = vi
      .fn<(key: string) => Promise<void>>()
      .mockRejectedValueOnce(
        new ApiError(401, '이 팀은 삭제 예정이라 키가 막혔어요. 팀 키로 되살릴 수 있어요.', 'TEAM_DELETION_SCHEDULED'),
      )
      .mockResolvedValueOnce(undefined);
    render(<ConnectScreen onConnect={onConnect} />);
    fireEvent.click(screen.getAllByRole('button', { name: '시작하기' })[0]);
    fireEvent.change(screen.getByLabelText('팀 키 또는 개인 키'), { target: { value: 'tai_t_test_only' } });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));
    fireEvent.click(await screen.findByRole('button', { name: '이 팀 되살리기' }));
    await waitFor(() => expect(onConnect).toHaveBeenCalledTimes(2));
    const restore = fetchMock.mock.calls.find(([u]) => String(u) === '/api/team-restore')!;
    expect(JSON.parse(String(restore[1]?.body))).toEqual({ key: 'tai_t_test_only' });
  });

  it('다른 이유로 막히면 되살리기 단추를 보이지 않는다', async () => {
    const onConnect = vi.fn(async () => {
      throw new ApiError(401, '키가 올바르지 않습니다.');
    });
    render(<ConnectScreen onConnect={onConnect} />);
    fireEvent.click(screen.getAllByRole('button', { name: '시작하기' })[0]);
    fireEvent.change(screen.getByLabelText('팀 키 또는 개인 키'), { target: { value: 'tai_t_wrong' } });
    fireEvent.click(screen.getByRole('button', { name: '접속하기' }));
    expect(await screen.findByText('키가 올바르지 않습니다.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '이 팀 되살리기' })).toBeNull();
  });
});
