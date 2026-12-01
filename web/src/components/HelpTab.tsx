import { useEffect, useMemo, useState } from 'react';
import { Download, FileText, LifeBuoy, Search } from 'lucide-react';
import { GUIDE_DOCS, screenshotUrl, type GuideDoc } from '@/guide/content';
import { Markdown } from '@/guide/Markdown';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Badge } from '@/components/ui/badge';
import { cn } from '@/lib/utils';
import { EmptyState, ErrorAlert, Mono } from './common';

/** 자료실 목록 주소. 배포 스크립트가 파일을 올리면서 만든다(deploy/downloads_index.py). */
export const LIBRARY_INDEX_URL = '/downloads/index.json';
export const LIBRARY_VIEW = 'library';

export interface LibraryItem {
  file: string;
  name: string;
  version: string | null;
  size: number;
  sha256: string;
  checksumFile: string | null;
  description: string;
}

const SAFE_FILE = /^[\w][\w.-]*$/;
const SHA256 = /^[0-9a-f]{64}$/;

/** 목록 파일에서 모양이 맞는 항목만 남긴다(파일 이름은 /downloads/ 아래 이름만). */
export function parseLibrary(data: unknown): LibraryItem[] {
  const items = (data as { items?: unknown })?.items;
  if (!Array.isArray(items)) throw new Error('자료실 목록 모양이 맞지 않아요.');
  return items.flatMap((raw): LibraryItem[] => {
    const it = raw as Record<string, unknown>;
    if (typeof it.file !== 'string' || !SAFE_FILE.test(it.file)) return [];
    if (typeof it.sha256 !== 'string' || !SHA256.test(it.sha256)) return [];
    const checksum = typeof it.checksumFile === 'string' && SAFE_FILE.test(it.checksumFile) ? it.checksumFile : null;
    return [{
      file: it.file,
      name: typeof it.name === 'string' && it.name ? it.name : it.file,
      version: typeof it.version === 'string' && it.version ? it.version : null,
      size: typeof it.size === 'number' && it.size >= 0 ? it.size : 0,
      sha256: it.sha256,
      checksumFile: checksum,
      description: typeof it.description === 'string' ? it.description : '',
    }];
  });
}

export function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}

function matches(doc: GuideDoc, q: string): boolean {
  const needle = q.trim().toLowerCase();
  if (!needle) return true;
  return `${doc.title}\n${doc.summary}\n${doc.body}`.toLowerCase().includes(needle);
}

type LoadState =
  | { status: 'loading' }
  | { status: 'missing' }
  | { status: 'error'; message: string }
  | { status: 'ready'; items: LibraryItem[] };

function Library() {
  const [state, setState] = useState<LoadState>({ status: 'loading' });
  useEffect(() => {
    let cancelled = false;
    fetch(LIBRARY_INDEX_URL, { credentials: 'same-origin', cache: 'no-cache' })
      .then(async (res) => {
        if (res.status === 404) return { status: 'missing' } as const;
        if (!res.ok) throw new Error(`자료실 목록을 읽지 못했어요(HTTP ${res.status}).`);
        const type = res.headers.get('Content-Type') ?? '';
        // 개발 서버처럼 목록이 없으면 index.html이 돌아올 수 있다.
        if (!type.includes('json')) return { status: 'missing' } as const;
        return { status: 'ready', items: parseLibrary(await res.json()) } as const;
      })
      .catch((err: unknown) => ({ status: 'error', message: err instanceof Error ? err.message : '자료실 목록을 읽지 못했어요.' }) as const)
      .then((next) => {
        if (!cancelled) setState(next);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  return (
    <div className="flex flex-col gap-4">
      <div>
        <h2 className="text-xl font-semibold">자료실</h2>
        <p className="text-muted-foreground">
          받은 파일은 같이 있는 <Mono>.sha256</Mono>으로 확인해요: <Mono>shasum -a 256 -c &lt;파일&gt;.sha256</Mono>
        </p>
      </div>
      {state.status === 'loading' && <EmptyState>자료실 목록을 읽는 중이에요…</EmptyState>}
      {state.status === 'error' && <ErrorAlert>{state.message}</ErrorAlert>}
      {state.status === 'missing' && (
        <EmptyState>
          자료실 목록이 아직 없어요. 서버에 배포할 때 만들어져요(<Mono>/downloads/index.json</Mono>). 급하면 팀장에게 파일을 받아요.
        </EmptyState>
      )}
      {state.status === 'ready' && state.items.length === 0 && <EmptyState>올라온 파일이 없어요.</EmptyState>}
      {state.status === 'ready' && state.items.length > 0 && (
        <ul aria-label="내려받기 목록" className="flex flex-col gap-3">
          {state.items.map((it) => (
            <li key={it.file}>
              <Card>
                <CardContent className="flex flex-col gap-2">
                  <div className="flex flex-wrap items-center gap-2">
                    <strong className="text-base font-semibold">{it.name}</strong>
                    {it.version && <Badge variant="secondary">버전 {it.version}</Badge>}
                    <span className="text-sm text-muted-foreground">{formatSize(it.size)}</span>
                  </div>
                  {it.description && <p className="text-sm">{it.description}</p>}
                  <div className="flex flex-wrap items-center gap-3 text-sm">
                    <a className="inline-flex items-center gap-1 text-primary underline" href={`/downloads/${encodeURIComponent(it.file)}`} download>
                      <Download aria-hidden="true" className="size-4" />
                      <Mono>{it.file}</Mono>
                    </a>
                    {it.checksumFile && (
                      <a className="text-primary underline" href={`/downloads/${encodeURIComponent(it.checksumFile)}`} download>
                        체크섬 파일
                      </a>
                    )}
                  </div>
                  <div className="text-sm text-muted-foreground">
                    SHA-256 <Mono className="break-all">{it.sha256}</Mono>
                  </div>
                </CardContent>
              </Card>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

export function HelpTab({ initialDoc = null }: { initialDoc?: string | null }) {
  const [query, setQuery] = useState('');
  const [view, setView] = useState<string>(() =>
    initialDoc && (initialDoc === LIBRARY_VIEW || GUIDE_DOCS.some((d) => d.slug === initialDoc)) ? initialDoc : 'index',
  );
  const features = useMemo(() => GUIDE_DOCS.filter((d) => d.kind === 'feature' && matches(d, query)), [query]);
  const troubleshooting = GUIDE_DOCS.find((d) => d.kind === 'troubleshooting');
  const current = GUIDE_DOCS.find((d) => d.slug === view);

  const navButton = (id: string, label: string, sub?: string) => (
    <button
      key={id}
      type="button"
      aria-current={view === id ? 'page' : undefined}
      onClick={() => setView(id)}
      className={cn(
        'flex w-full flex-col items-start rounded-md px-2 py-1.5 text-left hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none',
        view === id && 'bg-accent font-semibold',
      )}
    >
      <span className="text-base">{label}</span>
      {sub && <span className="text-sm font-normal text-muted-foreground">{sub}</span>}
    </button>
  );

  return (
    <div className="flex flex-col gap-4 lg:flex-row lg:items-start">
      <Card className="lg:sticky lg:top-4 lg:w-72 lg:shrink-0">
        <CardHeader>
          <CardTitle>
            <h1 className="flex items-center gap-2 text-lg font-semibold">
              <LifeBuoy aria-hidden="true" className="size-5" />
              도움말·자료실
            </h1>
          </CardTitle>
        </CardHeader>
        <CardContent className="flex flex-col gap-3">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="help-search">기능 찾기</Label>
            <div className="relative">
              <Search aria-hidden="true" className="pointer-events-none absolute top-1/2 left-2 size-4 -translate-y-1/2 text-muted-foreground" />
              <Input id="help-search" type="search" className="pl-8" placeholder="예: 겹침, 키, IntelliJ" value={query}
                onChange={(e) => setQuery(e.target.value)} />
            </div>
          </div>
          <nav aria-label="도움말 목록" className="flex flex-col gap-1">
            {navButton('index', '처음 읽기')}
            <span className="mt-2 px-2 text-sm font-semibold text-muted-foreground">기능</span>
            {features.length === 0 && <p className="px-2 text-sm text-muted-foreground">맞는 기능이 없어요.</p>}
            {features.map((d) => navButton(d.slug, d.title, query ? d.summary : undefined))}
            <span className="mt-2 px-2 text-sm font-semibold text-muted-foreground">더 보기</span>
            {troubleshooting && navButton(troubleshooting.slug, troubleshooting.title)}
            {navButton(LIBRARY_VIEW, '자료실 (내려받기)')}
          </nav>
        </CardContent>
      </Card>

      <Card className="min-w-0 grow">
        <CardContent>
          {view === LIBRARY_VIEW ? (
            <Library />
          ) : current ? (
            <article aria-label={current.title} className="flex flex-col gap-3">
              <div>
                <h2 className="flex items-center gap-2 text-2xl font-semibold">
                  <FileText aria-hidden="true" className="size-5" />
                  {current.title}
                </h2>
                {current.summary && <p className="text-muted-foreground">{current.summary}</p>}
              </div>
              <Markdown source={current.body} onOpenDoc={setView} resolveImage={screenshotUrl} />
            </article>
          ) : (
            <EmptyState>문서를 찾지 못했어요.</EmptyState>
          )}
        </CardContent>
      </Card>
    </div>
  );
}
