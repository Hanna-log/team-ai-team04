import { useEffect, useId, useMemo, useRef, useState, type ComponentType, type KeyboardEvent, type SVGProps } from 'react';
import { Search } from 'lucide-react';
import { cn } from '@/lib/utils';
import type { SearchHit } from '../search';
import { HitPreview } from './SearchHitParts';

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

/** ⌘K 창의 기록 검색. 없으면 화면 이동·새 카드만 한다. */
export interface PaletteSearch {
  /** 검색어로 미리 볼 결과(최대 6개) */
  preview: (query: string, signal: AbortSignal) => Promise<SearchHit[]>;
  /** 검색 화면에서 모든 결과 보기 */
  openAll: (query: string) => void;
  /** 결과 하나 열기(세션·카드·커밋) */
  openHit: (hit: SearchHit) => void;
}

interface CommandPaletteProps {
  open: boolean;
  onClose: () => void;
  actions: PaletteAction[];
  search?: PaletteSearch;
}

type Option =
  | { type: 'action'; id: string; group: string; action: PaletteAction }
  | { type: 'all'; id: string; group: string; query: string }
  | { type: 'hit'; id: string; group: string; hit: SearchHit };

const SEARCH_GROUP = '기록 검색';

/**
 * ⌘K 창: 기록 검색, 화면 이동, 새 카드. 입력하면 맞는 명령이 먼저 오고, 그다음 "모든 결과 보기"와 기록 미리 보기가 온다. 맞는 명령이 없으면
 * Enter는 검색 화면으로 간다.
 */
export function CommandPalette({ open, onClose, actions, search }: CommandPaletteProps) {
  const [query, setQuery] = useState('');
  const [active, setActive] = useState(0);
  const [hits, setHits] = useState<SearchHit[]>([]);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);
  const listId = useId();
  const returnFocus = useRef<HTMLElement | null>(null);
  const trimmed = query.trim();

  useEffect(() => {
    if (!open || !search || !trimmed) {
      setHits([]);
      setSearching(false);
      setSearchError(false);
      return;
    }
    const controller = new AbortController();
    setSearching(true);
    const timer = window.setTimeout(() => {
      search
        .preview(trimmed, controller.signal)
        .then((found) => {
          if (!controller.signal.aborted) {
            setHits(found.slice(0, 6));
            setSearchError(false);
          }
        })
        .catch(() => {
          if (!controller.signal.aborted) {
            setHits([]);
            setSearchError(true);
          }
        })
        .finally(() => {
          if (!controller.signal.aborted) setSearching(false);
        });
    }, 200);
    return () => {
      controller.abort();
      window.clearTimeout(timer);
    };
  }, [open, search, trimmed]);

  const options: Option[] = useMemo(() => {
    const q = trimmed.toLowerCase();
    const matched = (q ? actions.filter((a) => a.label.toLowerCase().includes(q)) : actions).map(
      (a): Option => ({ type: 'action', id: a.id, group: a.group, action: a }),
    );
    if (!search || !q) return matched;
    return [
      ...matched,
      { type: 'all', id: 'search-all', group: SEARCH_GROUP, query: trimmed },
      ...hits.map((h): Option => ({ type: 'hit', id: `hit-${h.kind}-${h.id}`, group: SEARCH_GROUP, hit: h })),
    ];
  }, [actions, trimmed, search, hits]);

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

  useEffect(() => {
    setActive((i) => (i < options.length ? i : 0));
  }, [options.length]);

  if (!open) return null;

  function run(option: Option | undefined) {
    if (!option) return;
    onClose();
    if (option.type === 'action') option.action.run();
    else if (option.type === 'all') search?.openAll(option.query);
    else search?.openHit(option.hit);
  }

  function handleKey(e: KeyboardEvent<HTMLDivElement>) {
    if (e.key === 'Escape') {
      e.preventDefault();
      onClose();
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      setActive((i) => (options.length ? (i + 1) % options.length : 0));
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      setActive((i) => (options.length ? (i - 1 + options.length) % options.length : 0));
    } else if (e.key === 'Enter') {
      e.preventDefault();
      run(options[active]);
    } else if (e.key === 'Tab') {
      // 창 안에서만 돈다(입력 칸 하나).
      e.preventDefault();
      inputRef.current?.focus();
    }
  }

  const groups = [...new Set(options.map((o) => o.group))];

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
            aria-activedescendant={options[active] ? `${listId}-${options[active].id}` : undefined}
            aria-label={search ? '검색어나 이동할 곳' : '이동할 곳'}
            placeholder={search ? '기록 검색, 화면 이름이나 \'새 카드\'' : "화면 이름이나 '새 카드'를 입력해요"}
            value={query}
            onChange={(e) => {
              setQuery(e.target.value);
              setActive(0);
            }}
            className="h-11 min-w-0 flex-1 bg-transparent text-base outline-none placeholder:text-muted-foreground"
          />
          <kbd className="rounded-sm border border-border px-1.5 text-xs text-muted-foreground">Esc</kbd>
        </div>
        <ul id={listId} role="listbox" aria-label="이동할 곳" className="max-h-96 overflow-y-auto p-1.5">
          {groups.map((group) => (
            <li key={group} role="presentation">
              <div className="flex items-center gap-2 px-2 pt-2 pb-1 text-xs font-semibold text-muted-foreground">
                {group}
                {group === SEARCH_GROUP && searching && <span className="font-normal">찾는 중…</span>}
              </div>
              <ul role="presentation">
                {options
                  .filter((o) => o.group === group)
                  .map((o) => {
                    const index = options.indexOf(o);
                    return (
                      <li
                        key={o.id}
                        id={`${listId}-${o.id}`}
                        role="option"
                        aria-selected={index === active}
                        onMouseEnter={() => setActive(index)}
                        onClick={() => run(o)}
                        className={cn(
                          'flex cursor-pointer items-center gap-2 rounded-md px-2 py-1.5 text-base',
                          index === active && 'bg-accent outline-2 outline-emphasis',
                        )}
                      >
                        <OptionBody option={o} />
                      </li>
                    );
                  })}
              </ul>
              {group === SEARCH_GROUP && !searching && trimmed && hits.length === 0 && (
                <div className="px-2 py-1.5 text-sm text-muted-foreground">
                  {searchError ? '미리 보기를 불러오지 못했어요. Enter로 검색 화면에서 찾아요.' : '미리 볼 기록이 없어요.'}
                </div>
              )}
            </li>
          ))}
          {options.length === 0 && <li className="px-2 py-3 text-sm text-muted-foreground">맞는 항목이 없어요.</li>}
        </ul>
        <div className="flex items-center gap-3 border-t border-border bg-muted px-3 py-2 text-xs text-muted-foreground">
          <span>
            <kbd className="font-mono">↑↓</kbd> 옮기기
          </span>
          <span>
            <kbd className="font-mono">Enter</kbd> {search ? '열기 · 검색 화면' : '열기'}
          </span>
          {search && <span className="ml-auto hidden sm:inline">파일·사람·기간은 검색 화면에서 걸러요</span>}
        </div>
      </div>
    </div>
  );
}

function OptionBody({ option }: { option: Option }) {
  if (option.type === 'action') {
    const Icon = option.action.icon;
    return (
      <>
        <Icon aria-hidden="true" className="size-4 text-foreground-2" />
        <span className="flex-1">{option.action.label}</span>
        {option.action.hint && (
          <kbd className="rounded-sm border border-border px-1.5 font-mono text-xs text-muted-foreground">{option.action.hint}</kbd>
        )}
      </>
    );
  }
  if (option.type === 'all') {
    return (
      <>
        <Search aria-hidden="true" className="size-4 text-foreground-2" />
        <span className="min-w-0 flex-1 truncate">
          ‘{option.query}’ 모든 결과 보기
        </span>
      </>
    );
  }
  return <HitPreview hit={option.hit} />;
}

/** 입력 칸·편집 영역에 있을 때는 한 글자 단축키를 쓰지 않는다. */
export function isTypingTarget(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false;
  const tag = target.tagName;
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || target.isContentEditable;
}
