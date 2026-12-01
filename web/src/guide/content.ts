/**
 * 설명서 원본(docs/guide)과 캡처(docs/design/screenshots)를 빌드할 때 넣는다(ADR 0015).
 * 고칠 곳은 docs/guide 한 곳이다. MD·PDF도 같은 원본에서 scripts/build-guide.sh가 만든다.
 */
const rawDocs = import.meta.glob<string>('../../../docs/guide/**/*.md', {
  eager: true,
  query: '?raw',
  import: 'default',
});

const screenshots = import.meta.glob<string>('../../../docs/design/screenshots/*.png', {
  eager: true,
  query: '?url',
  import: 'default',
});

export type GuideKind = 'index' | 'feature' | 'troubleshooting';

export interface GuideDoc {
  slug: string;
  kind: GuideKind;
  title: string;
  summary: string;
  /** 첫 제목과 한 줄 소개를 뺀 본문 */
  body: string;
}

/** 파일 이름(`NN-slug.md`)에서 링크용 이름을 만든다. */
export function slugOf(path: string): string {
  const name = path.split('/').pop() ?? path;
  return name.replace(/\.md$/, '').replace(/^\d+-/, '');
}

export function parseDoc(path: string, raw: string): GuideDoc {
  const lines = raw.replace(/\r\n/g, '\n').split('\n');
  let i = 0;
  let title = slugOf(path);
  let summary = '';
  while (i < lines.length && !lines[i].trim()) i++;
  if (lines[i]?.startsWith('# ')) title = lines[i++].slice(2).trim();
  while (i < lines.length && !lines[i].trim()) i++;
  if (lines[i]?.startsWith('> ')) summary = lines[i++].slice(2).trim();
  const kind: GuideKind = path.includes('/features/')
    ? 'feature'
    : slugOf(path) === 'index'
      ? 'index'
      : 'troubleshooting';
  return { slug: slugOf(path), kind, title, summary, body: lines.slice(i).join('\n').trim() };
}

export function buildDocs(raws: Record<string, string>): GuideDoc[] {
  return Object.keys(raws)
    .sort()
    .map((p) => parseDoc(p, raws[p]));
}

export const GUIDE_DOCS: readonly GuideDoc[] = buildDocs(rawDocs);

const screenshotByName: Record<string, string> = Object.fromEntries(
  Object.entries(screenshots).map(([p, url]) => [p.split('/').pop() ?? p, url]),
);

/** 문서 속 그림 경로를 빌드된 캡처 주소로 바꾼다. 모르는 그림이면 null(그림 대신 설명 글을 보인다). */
export function screenshotUrl(src: string): string | null {
  if (!src.includes('design/screenshots/')) return null;
  return screenshotByName[src.split('/').pop() ?? ''] ?? null;
}
