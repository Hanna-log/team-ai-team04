import { useEffect, useId, useRef, useState, type ComponentType, type ReactNode, type SVGProps } from 'react';
import { Menu, X } from 'lucide-react';
import { cn } from '@/lib/utils';

export interface NavItem<T extends string> {
  id: T;
  label: string;
  icon: ComponentType<SVGProps<SVGSVGElement>>;
  /** 메뉴 옆 숫자(예: 공용 규칙 승인 대기 수). 0이면 숨긴다. */
  count?: number;
  /** 숫자의 뜻(스크린 리더용, 예: '승인 대기') */
  countLabel?: string;
}

interface AppShellProps<T extends string> {
  /** 위 가로 메뉴 항목. 새 화면은 이 배열에 한 줄을 더해 추가한다. */
  navItems: readonly NavItem<T>[];
  /** 지금 화면이 속한 메뉴 */
  current: T;
  onNavigate: (id: T) => void;
  /** 왼쪽 로고·팀 이름 */
  brand: ReactNode;
  /** 오른쪽 동작(검색, 밝기, 새 카드, 로그아웃 등) */
  actions?: ReactNode;
  children: ReactNode;
}

const MAIN_ID = 'main-content';

/**
 * 위 가로 메뉴 + 본문으로 된 공통 앱 틀(시안 C). 좁은 화면에서는 메뉴가 '메뉴' 단추 아래로 접힌다. 맨 앞의 '본문 바로가기'가 메뉴를
 * 건너뛰고, 접힌 메뉴는 열면 첫 항목으로 포커스가 가고 Esc로 닫으면 '메뉴' 단추로 돌아온다.
 */
export function AppShell<T extends string>({ navItems, current, onNavigate, brand, actions, children }: AppShellProps<T>) {
  const [open, setOpen] = useState(false);
  const menuId = useId();
  const toggleRef = useRef<HTMLButtonElement>(null);
  const menuRef = useRef<HTMLElement>(null);

  useEffect(() => {
    if (!open) return;
    menuRef.current?.querySelector<HTMLButtonElement>('button')?.focus();
    function onKey(e: KeyboardEvent) {
      if (e.key === 'Escape') {
        e.preventDefault();
        setOpen(false);
        toggleRef.current?.focus();
      }
    }
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open]);

  function go(id: T) {
    setOpen(false);
    onNavigate(id);
  }

  const links = (vertical: boolean) =>
    navItems.map((item) => {
      const Icon = item.icon;
      const active = item.id === current;
      return (
        <button
          key={item.id}
          type="button"
          aria-current={active ? 'page' : undefined}
          onClick={() => go(item.id)}
          className={cn(
            'inline-flex h-8 items-center gap-1.5 rounded-md px-2.5 text-base font-medium whitespace-nowrap text-foreground-2 transition-colors hover:bg-accent hover:text-foreground',
            vertical && 'h-10 w-full justify-start',
            active && 'bg-muted font-semibold text-foreground',
          )}
        >
          <Icon aria-hidden="true" className="size-3.5 shrink-0" />
          {item.label}
          {!!item.count && item.count > 0 && (
            <span className="rounded-full border border-signal-unapproved-rule-border bg-signal-unapproved-rule-bg px-1.5 font-mono text-xs font-semibold text-signal-unapproved-rule">
              {item.count}
              {item.countLabel && <span className="sr-only"> {item.countLabel}</span>}
            </span>
          )}
        </button>
      );
    });

  return (
    <div className="flex min-h-screen flex-col bg-background">
      <a
        href={`#${MAIN_ID}`}
        className="sr-only z-50 rounded-md bg-primary px-3 py-2 text-sm font-semibold text-primary-foreground focus:not-sr-only focus:fixed focus:top-2 focus:left-2"
      >
        본문 바로가기
      </a>
      <header className="sticky top-0 z-30 border-b border-border bg-card">
        <div className="flex min-h-12 flex-wrap items-center gap-x-3.5 gap-y-1 px-4 py-1.5 md:px-5">
          <div className="flex min-w-0 items-center gap-2">{brand}</div>
          <nav aria-label="주요 메뉴" className="hidden items-center gap-0.5 md:flex">
            {links(false)}
          </nav>
          <div className="ml-auto flex flex-wrap items-center gap-1.5">
            {actions}
            <button
              ref={toggleRef}
              type="button"
              className="inline-flex h-8 items-center gap-1.5 rounded-md border border-border px-2.5 text-sm font-medium text-foreground-2 hover:bg-accent md:hidden"
              aria-expanded={open}
              aria-controls={menuId}
              onClick={() => setOpen((v) => !v)}
            >
              {open ? <X aria-hidden="true" className="size-3.5" /> : <Menu aria-hidden="true" className="size-3.5" />}
              메뉴
            </button>
          </div>
        </div>
        {open && (
          <nav
            ref={menuRef}
            id={menuId}
            aria-label="주요 메뉴(접힘)"
            className="flex flex-col gap-0.5 border-t border-border px-3 py-2 md:hidden"
          >
            {links(true)}
          </nav>
        )}
      </header>
      <main id={MAIN_ID} tabIndex={-1} className="min-w-0 flex-1 focus:outline-none">
        <div className="mx-auto flex max-w-7xl flex-col gap-4 px-4 pt-4.5 pb-7 md:px-5">{children}</div>
      </main>
    </div>
  );
}
