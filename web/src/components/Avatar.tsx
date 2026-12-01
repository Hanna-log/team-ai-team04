import { cn } from '@/lib/utils';

/** 사람별 색 8개(docs/design.md 토큰 표의 person-1~8). 순서를 바꾸면 모든 팀원의 색이 바뀐다. */
const PERSON_BG = [
  'bg-person-1',
  'bg-person-2',
  'bg-person-3',
  'bg-person-4',
  'bg-person-5',
  'bg-person-6',
  'bg-person-7',
  'bg-person-8',
] as const;

/** 이름 → 색 번호(1~8): 이름 글자(UTF-16 코드 단위) 값의 합을 8로 나눈 나머지 + 1. 같은 이름은 어디서나 같은 색이다. */
export function personColorIndex(name: string): number {
  let sum = 0;
  for (let i = 0; i < name.length; i++) sum += name.charCodeAt(i);
  return (sum % PERSON_BG.length) + 1;
}

/** 아바타 글자: 두 글자 이하면 그대로, 길면 끝 두 글자(김예준 → 예준). */
export function initials(name: string): string {
  const trimmed = name.trim();
  return trimmed.length <= 2 ? trimmed : trimmed.slice(-2);
}

interface AvatarProps {
  name: string;
  size?: 'sm' | 'md' | 'xs';
  /** 있으면 접속 점을 붙인다(true 초록 = 지금 작업 중, false 회색) */
  live?: boolean;
  className?: string;
}

/** 사람별 색 동그라미. 이름 글자와 함께 써서 색만으로 사람을 구분하지 않는다. */
export function Avatar({ name, size = 'md', live, className }: AvatarProps) {
  const text = size === 'xs' ? initials(name).slice(0, 1) : initials(name);
  return (
    <span
      aria-hidden="true"
      data-person-color={personColorIndex(name)}
      className={cn(
        'relative inline-grid shrink-0 place-items-center rounded-full font-bold text-white',
        PERSON_BG[personColorIndex(name) - 1],
        size === 'md' && 'size-6.5 text-xs',
        size === 'sm' && 'size-5.5 text-2xs',
        size === 'xs' && 'size-4 text-2xs',
        className,
      )}
    >
      {text}
      {live !== undefined && (
        <i
          className={cn(
            'absolute -right-px -bottom-px size-2.5 rounded-full border-2 border-card',
            live ? 'bg-live' : 'bg-input',
          )}
        />
      )}
    </span>
  );
}
