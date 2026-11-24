import type { ComponentType, ReactNode, SVGProps } from 'react';
import { cn } from '@/lib/utils';
import { Separator } from '@/components/ui/separator';
import { ThemeToggle } from '@/theme';

export interface NavItem<T extends string> {
  id: T;
  label: string;
  icon: ComponentType<SVGProps<SVGSVGElement>>;
}

interface AppShellProps<T extends string> {
  /** 메뉴 항목. 새 화면(계획판, 공용 규칙 등)은 이 배열에 한 줄을 더해 추가한다. */
  navItems: readonly NavItem<T>[];
  current: T;
  onNavigate: (id: T) => void;
  /** 메뉴 위쪽 팀 정보 영역 */
  header: ReactNode;
  /** 메뉴 아래쪽 동작(키 변경 등) */
  footer?: ReactNode;
  children: ReactNode;
}

/** 왼쪽 메뉴 + 본문으로 된 공통 앱 틀. 좁은 화면에서는 메뉴가 위로 쌓인다. */
export function AppShell<T extends string>({
  navItems,
  current,
  onNavigate,
  header,
  footer,
  children,
}: AppShellProps<T>) {
  return (
    <div className="flex min-h-screen flex-col bg-background md:flex-row">
      <aside className="flex shrink-0 flex-col gap-3 border-b border-sidebar-border bg-sidebar p-3 text-sidebar-foreground md:sticky md:top-0 md:h-screen md:w-56 md:border-r md:border-b-0">
        <div className="flex flex-col gap-1.5 px-1">{header}</div>
        <Separator />
        <nav aria-label="주요 메뉴" className="flex flex-row flex-wrap gap-1 md:flex-col">
          {navItems.map((item) => {
            const Icon = item.icon;
            const active = item.id === current;
            return (
              <button
                key={item.id}
                type="button"
                aria-current={active ? 'page' : undefined}
                onClick={() => onNavigate(item.id)}
                className={cn(
                  'flex h-8 items-center gap-2 rounded-md px-2 text-left text-base text-muted-foreground transition-colors hover:bg-sidebar-accent hover:text-sidebar-accent-foreground focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none',
                  active && 'bg-sidebar-accent font-semibold text-sidebar-accent-foreground',
                )}
              >
                <Icon aria-hidden="true" className="size-4 shrink-0" />
                {item.label}
              </button>
            );
          })}
        </nav>
        <div className="flex flex-row flex-wrap items-center gap-2 md:mt-auto md:flex-col md:items-stretch">
          <ThemeToggle />
          {footer}
        </div>
      </aside>
      <main className="min-w-0 flex-1 p-4 md:p-6">
        <div className="mx-auto flex max-w-6xl flex-col gap-4">{children}</div>
      </main>
    </div>
  );
}
