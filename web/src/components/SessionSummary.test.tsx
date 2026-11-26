import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { SessionSummary } from './SessionSummary';
import type { StructuredSummary } from '../types';

const structured: StructuredSummary = {
  headline: '토큰 재발급 API 추가',
  status: 'in_progress',
  done: ['재발급 API 추가', '만료 검사 추가'],
  decisions: ['키 해시만 저장: 보안 기준'],
  headsUp: ['인증 응답 모양 바뀜'],
  remaining: ['만료 알림 남음'],
};
const auto = { cardTitle: '로그인 고치기', fileCount: 3, testsPassed: 2, testsFailed: 1, durationSeconds: 1500, agent: 'claude-code' };

describe('세션 요약', () => {
  it('기본 보기: 한 줄 요약·상태 배지·한 일·자동 칸 한 줄만 보이고 나머지는 접혀 있다', () => {
    render(<SessionSummary structured={structured} summary="글" auto={auto} />);
    expect(screen.getByText('토큰 재발급 API 추가')).toBeInTheDocument();
    expect(screen.getByText('진행 중').closest('[data-summary-status]')).toHaveAttribute('data-summary-status', 'in_progress');
    expect(screen.getByText('재발급 API 추가')).toBeInTheDocument();
    const autoLine = screen.getByTestId('summary-auto');
    expect(autoLine).toHaveTextContent('카드 로그인 고치기');
    expect(autoLine).toHaveTextContent('파일 3개');
    expect(autoLine).toHaveTextContent('✓2');
    expect(autoLine).toHaveTextContent('✗1');
    expect(autoLine).toHaveTextContent('25분');
    expect(screen.queryByText('키 해시만 저장: 보안 기준')).not.toBeInTheDocument();
    expect(screen.queryByText('만료 알림 남음')).not.toBeInTheDocument();
  });

  it('펼치면 결정과 이유·팀원이 알아야 할 것·남은 일이 보인다', () => {
    render(<SessionSummary structured={structured} summary="글" auto={auto} />);
    const toggle = screen.getByRole('button', { name: /결정·알릴 것·남은 일 보기/ });
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    const region = screen.getByRole('region', { name: '요약 자세히' });
    expect(region).toHaveTextContent('키 해시만 저장: 보안 기준');
    expect(region).toHaveTextContent('인증 응답 모양 바뀜');
    expect(region).toHaveTextContent('만료 알림 남음');
  });

  it('Codex 세션은 에이전트를 Codex로 보여 준다', () => {
    render(<SessionSummary structured={structured} summary="글" auto={{ ...auto, agent: 'codex' }} />);
    expect(screen.getByTestId('summary-auto')).toHaveTextContent('Codex');
  });

  it('Antigravity 세션은 에이전트를 Antigravity로 보여 준다', () => {
    render(<SessionSummary structured={structured} summary="글" auto={{ ...auto, agent: 'antigravity' }} />);
    expect(screen.getByTestId('summary-auto')).toHaveTextContent('Antigravity');
  });

  it('정해진 칸이 없으면 옛 자유 문장 요약을 그대로 보여 준다', () => {
    render(<SessionSummary structured={null} summary="옛 자유 문장 요약" auto={auto} />);
    expect(screen.getByText('옛 자유 문장 요약')).toBeInTheDocument();
    expect(screen.queryByRole('button')).not.toBeInTheDocument();
  });

  it('인수인계에서는 남은 일과 결정과 이유를 먼저 보여 준다', () => {
    render(<SessionSummary handoff structured={structured} summary="글" />);
    const text = document.body.textContent ?? '';
    expect(text.indexOf('만료 알림 남음')).toBeLessThan(text.indexOf('토큰 재발급 API 추가'));
    expect(text.indexOf('키 해시만 저장')).toBeLessThan(text.indexOf('토큰 재발급 API 추가'));
  });
});
