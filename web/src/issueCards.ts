import { EVERYONE } from './api';
import type { MemberInfo, WorkCard } from './types';

/** 담당자별 보기·가져오기에서 '담당자 없음'을 뜻하는 값. */
export const NOBODY = 'nobody';

/** GitHub 담당자에 지금 팀원(두 명 이상)이 모두 있으면 공통이다. 서버와 같은 규칙. */
export function isEveryone(logins: readonly string[], current: readonly MemberInfo[]): boolean {
  const lower = logins.map((l) => l.toLowerCase());
  return current.length > 1 && current.every((m) => Boolean(m.githubLogin) && lower.includes(m.githubLogin!.toLowerCase()));
}

/** 이슈는 GitHub 담당자 전원으로 찾는다(둘이 맡은 이슈는 두 사람 모두에게 나온다). 공통 이슈는 '공통'에만 나온다. */
export function issueMatchesWho(logins: readonly string[], who: string, current: readonly MemberInfo[]): boolean {
  if (!who) return true;
  const everyone = isEveryone(logins, current);
  if (who === EVERYONE) return everyone;
  if (who === NOBODY) return logins.length === 0;
  if (everyone) return false;
  const login = current.find((m) => m.id === who)?.githubLogin?.toLowerCase();
  return login !== undefined && logins.some((l) => l.toLowerCase() === login);
}

/** 가져오기만 하고 아직 아무 기록이 없는 할 일 이슈. */
export function isIdleIssue(card: WorkCard): boolean {
  return card.status === 'TODO' && Boolean(card.githubIssue) && (card.sessions ?? []).length === 0
    && (card.overlaps ?? []).length === 0 && !card.handoff;
}

export interface AssigneeGroup {
  key: string;
  label: string;
  cards: WorkCard[];
}

/** 이슈 카드는 GitHub 담당자로, 직접 만든 카드는 카드 담당자로 찾는다. */
export function matchesWho(card: WorkCard, who: string, current: readonly MemberInfo[]): boolean {
  if (!who || card.githubIssue) return issueMatchesWho(card.githubIssue?.assignees ?? [], who, current);
  return who === NOBODY ? !card.assignee : card.assignee?.memberId === who;
}

/**
 * 카드를 팀원별(내가 맨 앞) → 공통 → 미배정 순서로 나눈다. 여럿이 맡은 이슈는 먼저 맞는 한 곳에만 넣고, 지금 팀원이 아닌 사람만 맡은 카드는 맨 끝에
 * 모은다. 빈 묶음은 빼고, 내 묶음은 비어 있어도 남긴다.
 */
export function groupByAssignee(cards: readonly WorkCard[], current: readonly MemberInfo[], myMemberId?: string): AssigneeGroup[] {
  const people = [...current].sort((a, b) => Number(b.id === myMemberId) - Number(a.id === myMemberId));
  const groups: AssigneeGroup[] = [
    ...people.map((m) => ({ key: m.id, label: m.name, cards: [] })),
    { key: EVERYONE, label: '공통', cards: [] },
    { key: NOBODY, label: '미배정', cards: [] },
  ];
  const others: AssigneeGroup = { key: 'others', label: '그 밖의 담당자', cards: [] };
  for (const card of cards) {
    (groups.find((g) => matchesWho(card, g.key, current)) ?? others).cards.push(card);
  }
  return [...groups, others].filter((g) => g.cards.length > 0 || g.key === myMemberId);
}
