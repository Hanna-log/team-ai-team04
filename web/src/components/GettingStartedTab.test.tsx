import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { GettingStartedTab } from './GettingStartedTab';
import type { MeResponse } from '../types';

vi.mock('../api', () => ({
  api: {
    githubIssueSettings: vi.fn().mockResolvedValue(null),
    recordStatus: vi.fn().mockResolvedValue([]),
  },
}));

describe('시작하기 설정 명령 안내', () => {
  it('키 파일 방식을 먼저 보여 주고 --key는 대안으로 둔다', () => {
    const me = {
      kind: 'MEMBER',
      team: { id: 'team-1', name: '캡스톤 1팀', createdAt: '2026-11-24T02:00:00Z' },
      member: { id: 'mem-1', name: '김승호' },
    } as unknown as MeResponse;
    render(<GettingStartedTab me={me} members={[]} onOpenTeam={() => {}} />);

    const origin = window.location.origin;
    const keyFileCommand = screen.getByText(new RegExp(`--key-file '(~/Downloads|/c/Users/<Windows 사용자 이름>/Downloads)/teamai-key-김승호\\.txt'`));
    const keyCommand = screen.getByText(`bash .teamai/setup.sh --server '${origin}' --web '${origin}' --key '<발급받은_기록_키>'`);
    expect(keyFileCommand.compareDocumentPosition(keyCommand) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(keyCommand.closest('details')).not.toBeNull();
    expect(screen.getByText(/셸 기록에 남을 수 있어 키 파일 방식을 권합니다/)).toBeInTheDocument();
    expect(screen.getByText(/설치가 끝나면 받은 키 파일은 지우세요/)).toBeInTheDocument();
  });
});
