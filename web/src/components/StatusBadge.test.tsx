import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { SignalNotice, type SignalKind } from './SignalNotice';
import { StatusBadge, type CardStatus } from './StatusBadge';

describe('상태 배지', () => {
  it.each<[CardStatus, string]>([
    ['todo', '할 일'],
    ['in-progress', '진행 중'],
    ['in-review', '리뷰 중'],
    ['done', '완료'],
  ])('%s 상태는 색과 함께 "%s" 글자와 아이콘을 보여준다', (status, label) => {
    render(<StatusBadge status={status} />);
    const badge = screen.getByText(label);
    expect(badge.querySelector('svg')).not.toBeNull();
  });
});

describe('경고 표시', () => {
  it.each<[SignalKind, string]>([
    ['overlap', '겹침'],
    ['blocked', '막힘'],
    ['check-failed', '검사 실패'],
    ['n-plus-one', 'N+1 의심'],
    ['check-passed', '검사 통과'],
    ['unapproved-rule-change', '승인 안 된 규칙 변경'],
  ])('%s 종류는 "%s" 글자와 아이콘을 함께 보여준다', (kind, label) => {
    render(<SignalNotice kind={kind} />);
    expect(screen.getByText(label).querySelector('svg')).not.toBeNull();
  });

  it('설명이 있는 경고는 경고 상자로 알리고, 검사 통과는 상태 알림으로 보여준다', () => {
    render(
      <>
        <SignalNotice kind="overlap">web/src/App.tsx를 두 팀원이 함께 고치고 있어요.</SignalNotice>
        <SignalNotice kind="check-passed">모든 검사를 통과했어요.</SignalNotice>
      </>,
    );
    expect(screen.getByRole('alert')).toHaveTextContent('겹침web/src/App.tsx를 두 팀원이 함께 고치고 있어요.');
    expect(screen.getByRole('status')).toHaveTextContent('검사 통과');
  });
});
