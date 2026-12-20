import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';

const CHECK_MS = 5 * 60 * 1000;
const RELOADED_KEY = 'teamai-reloaded-for';

/** index.html에 적힌 시작 스크립트 주소. 배포할 때마다 파일 이름이 바뀐다. */
export function entryScript(html: string): string | null {
  return html.match(/<script[^>]*\bsrc="([^"]*\/assets\/[^"]+\.js)"/)?.[1] ?? null;
}

/** 쓰던 글이 있으면 새로고침으로 날리지 않는다. */
function hasDraft(): boolean {
  return [...document.querySelectorAll<HTMLInputElement | HTMLTextAreaElement>('textarea, input:not([type=checkbox]):not([type=radio]):not([type=hidden]):not([aria-hidden=true])')]
    .some((el) => el.value !== '');
}

function reloadedFor(): string | null {
  try { return sessionStorage.getItem(RELOADED_KEY); } catch { return null; }
}

/**
 * 탭을 열어 둔 채 서버가 새로 배포되면 예전 화면이 새 데이터를 계속 보여 준다. 탭으로 돌아올 때와 5분마다 새 버전을 확인해, 돌아왔을 때
 * 쓰던 글이 없으면 바로 새로고침하고 아니면 알림 띠를 보인다.
 */
export function NewVersionNotice({ current = document.querySelector('script[src*="/assets/"]')?.getAttribute('src') ?? null,
  reload = () => window.location.reload() }: { current?: string | null; reload?: () => void }) {
  const [stale, setStale] = useState(false);
  useEffect(() => {
    if (!current) return;
    let alive = true;
    async function check(returned: boolean) {
      try {
        const res = await fetch('/', { cache: 'no-store' });
        const latest = res.ok ? entryScript(await res.text()) : null;
        if (!alive || !latest || latest === current) return;
        // 새로고침했는데도 예전 화면이면(중간 캐시 등) 되풀이하지 않고 알림만 보인다.
        if (returned && !hasDraft() && reloadedFor() !== latest) {
          try { sessionStorage.setItem(RELOADED_KEY, latest); } catch { setStale(true); return; }
          reload();
          return;
        }
        setStale(true);
      } catch {
        // 서버에 잠깐 닿지 않으면 다음에 다시 확인한다.
      }
    }
    const onVisible = () => { if (document.visibilityState === 'visible') void check(true); };
    const timer = setInterval(() => void check(false), CHECK_MS);
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener('focus', onVisible);
    return () => {
      alive = false;
      clearInterval(timer);
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener('focus', onVisible);
    };
  }, [current, reload]);
  if (!stale) return null;
  return (
    <div role="status" className="flex flex-wrap items-center justify-center gap-2 border-b bg-muted px-4 py-2 text-sm">
      화면이 새 버전으로 바뀌었어요.
      <Button type="button" size="xs" onClick={reload}>새로고침</Button>
    </div>
  );
}
