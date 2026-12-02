import { useEffect, useRef, useState } from 'react';
import { RotateCcw, X } from 'lucide-react';
import { ApiError } from '../api';

/** '되돌리기'를 보이는 시간. 서버는 이보다 넉넉히(60초) 받는다. */
export const UNDO_MS = 8000;

export interface Undoable {
  /** 방금 한 일 한 줄(예: "#9 인수인계를 받았어요.") */
  message: string;
  /** 되돌리기를 눌렀을 때 부른다. 실패하면 오류 문구를 보인다. */
  undo: () => Promise<void>;
}

/**
 * 한 번 누름으로 남긴 기록을 잠깐 되돌리는 알림(ui/02). 화면 아래에 뜨고 {@link UNDO_MS} 뒤 사라진다. 마우스를 올리거나 포커스가 있으면 기다린다.
 * 화면을 옮겨도 남도록 화면 틀(App) 쪽에 하나만 둔다.
 */
export function UndoToast({ item, onClose }: { item: Undoable | null; onClose: () => void }) {
  const [state, setState] = useState<'idle' | 'busy' | 'done' | 'failed'>('idle');
  const [error, setError] = useState<string | null>(null);
  const [paused, setPaused] = useState(false);
  const closeRef = useRef(onClose);
  useEffect(() => {
    closeRef.current = onClose;
  }, [onClose]);

  useEffect(() => {
    setState('idle');
    setError(null);
  }, [item]);

  useEffect(() => {
    if (!item || paused || state === 'busy') return;
    const timer = window.setTimeout(() => closeRef.current(), state === 'idle' ? UNDO_MS : 3000);
    return () => window.clearTimeout(timer);
  }, [item, paused, state]);

  if (!item) return null;

  async function undo() {
    if (!item) return;
    setState('busy');
    try {
      await item.undo();
      setState('done');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '되돌리지 못했어요.');
      setState('failed');
    }
  }

  return (
    <div
      role="status"
      aria-live="polite"
      onMouseEnter={() => setPaused(true)}
      onMouseLeave={() => setPaused(false)}
      onFocus={() => setPaused(true)}
      onBlur={() => setPaused(false)}
      className="fixed inset-x-4 bottom-4 z-40 mx-auto flex max-w-md items-center gap-2 rounded-lg border border-border bg-popover px-3 py-2 text-base text-popover-foreground shadow-lg"
    >
      <span className="min-w-0 flex-1">
        {state === 'done' ? '되돌렸어요.' : state === 'failed' ? error : item.message}
      </span>
      {(state === 'idle' || state === 'busy') && (
        <button
          type="button"
          disabled={state === 'busy'}
          onClick={() => void undo()}
          className="inline-flex h-8 shrink-0 items-center gap-1 rounded-md border border-border bg-card px-2.5 text-sm font-semibold text-emphasis hover:bg-accent disabled:opacity-50"
        >
          <RotateCcw aria-hidden="true" className="size-3.5" />
          되돌리기
        </button>
      )}
      <button
        type="button"
        aria-label="알림 닫기"
        onClick={onClose}
        className="inline-flex size-8 shrink-0 items-center justify-center rounded-md text-muted-foreground hover:bg-accent hover:text-foreground"
      >
        <X aria-hidden="true" className="size-3.5" />
      </button>
    </div>
  );
}
