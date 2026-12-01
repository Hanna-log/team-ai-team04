import { useEffect, useId, useMemo, useRef, useState, type ComponentType, type KeyboardEvent, type SVGProps } from 'react';
import { Plus, Search } from 'lucide-react';
import { cn } from '@/lib/utils';

export interface PaletteAction {
  id: string;
  label: string;
  /** 묶음 제목(예: '화면 이동') */
  group: string;
  icon: ComponentType<SVGProps<SVGSVGElement>>;
  /** 오른쪽에 보일 단축키 글자 */
  hint?: string;
  run: () => void;
}

interface CommandPaletteProps {
  open: boolean;
  onClose: () => void;
  actions: PaletteAction[];
}

/** ⌘K 창: 화면 이동과 새 카드. 기록 검색은 다음 작업에서 이 창에 붙는다. */
export function CommandPalette({ open, onClose, actions }: CommandPaletteProps) {
  const [query, setQuery] = useState('');
  const [active, setActive] = useState(0);
  const inputRef = useRef<HTMLInputElement>(null);
  const listId = useId();
  const returnFocus = useRef<HTMLElement | null>(null);

  const shown = useMemo(() => {
    const q = query.trim().toLowerCase();
    return q ? actions.filter((a) => a.label.toLowerCase().includes(q)) : actions;
  }, [actions, query]);

  useEffect(() => {
    if (!open) return;
    returnFocus.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    setQuery('');
    setActive(0);
    inputRef.current?.focus();
    return () => {
      returnFocus.current?.focus?.();
    };
  }, [open]);

  if (!open) return null;

  function run(action: PaletteAction | undefined) {
    if (!action) return;
    onClose();
    action.run();
  }

  function handleKey(e: KeyboardEvent<HTMLDivElement>) {
    if (e.key === 'Escape') {
      e.preventDefault();
      onClose();
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      setActive((i) => (shown.length ? (i + 1) % shown.length : 0));
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      setActive((i) => (shown.length ? (i - 1 + shown.length) % shown.length : 0));
    } else if (e.key === 'Enter') {
      e.preventDefault();
      run(shown[active]);
    } else if (e.key === 'Tab') {
      // 창 안에서만 돈다(입력 칸 하나).
      e.preventDefault();
      inputRef.current?.focus();
    }
  }

  const groups = [...new Set(shown.map((a) => a.group))];

  return (
    <div className="fixed inset-0 z-50 flex items-start justify-center bg-foreground/30 px-4 pt-24" onMouseDown={onClose}>
      <div
        role="dialog"
        aria-modal="true"
        aria-label="빠른 이동"
        className="w-full max-w-lg overflow-hidden rounded-lg border border-border bg-card text-foreground shadow-lg"
        onMouseDown={(e) => e.stopPropagation()}
        onKeyDown={handleKey}
      >
        <div className="flex items-center gap-2 border-b border-border px-3">
          <Search aria-hidden="true" className="size-4 text-muted-foreground" />
          <input
            ref={inputRef}
            role="combobox"
            aria-expanded="true"
            aria-controls={listId}
            aria-activedescendant={shown[active] ? `${listId}-${shown[active].id}` : undefined}
            aria-label="이동할 곳"
            placeholder="화면 이름이나 '새 카드'를 입력해요"
            value={query}
            onChange={(e) => {
              setQuery(e.target.value);
              setActive(0);
            }}
            className="h-11 min-w-0 flex-1 bg-transparent text-base outline-none placeholder:text-muted-foreground"
          />
          <kbd className="rounded-sm border border-border px-1.5 text-xs text-muted-foreground">Esc</kbd>
        </div>
        <ul id={listId} role="listbox" aria-label="이동할 곳" className="max-h-80 overflow-y-auto p-1.5">
          {groups.map((group) => (
            <li key={group} role="presentation">
              <div className="px-2 pt-2 pb-1 text-xs font-semibold text-muted-foreground">{group}</div>
              <ul role="presentation">
                {shown
                  .filter((a) => a.group === group)
                  .map((a) => {
                    const index = shown.indexOf(a);
                    const Icon = a.icon;
                    return (
                      <li
                        key={a.id}
                        id={`${listId}-${a.id}`}
                        role="option"
                        aria-selected={index === active}
                        onMouseEnter={() => setActive(index)}
                        onClick={() => run(a)}
                        className={cn(
                          'flex cursor-pointer items-center gap-2 rounded-md px-2 py-1.5 text-base',
                          index === active && 'bg-accent outline-2 outline-emphasis',
                        )}
                      >
                        <Icon aria-hidden="true" className="size-4 text-foreground-2" />
                        <span className="flex-1">{a.label}</span>
                        {a.hint && (
                          <kbd className="rounded-sm border border-border px-1.5 font-mono text-xs text-muted-foreground">{a.hint}</kbd>
                        )}
                      </li>
                    );
                  })}
              </ul>
            </li>
          ))}
          {shown.length === 0 && <li className="px-2 py-3 text-sm text-muted-foreground">맞는 항목이 없어요.</li>}
        </ul>
        <div className="flex items-center gap-2 border-t border-border bg-muted px-3 py-2 text-xs text-muted-foreground">
          <Plus aria-hidden="true" className="size-3" />
          기록 검색(파일·사람·기간)은 다음 작업에서 이 창에 들어와요.
        </div>
      </div>
    </div>
  );
}

/** 입력 칸·편집 영역에 있을 때는 한 글자 단축키를 쓰지 않는다. */
export function isTypingTarget(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false;
  const tag = target.tagName;
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || target.isContentEditable;
}
