import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { HelpTab, parseLibrary } from './HelpTab';
import { Markdown, classifyLink } from '@/guide/Markdown';
import { GUIDE_DOCS } from '@/guide/content';

const sha = 'a'.repeat(64);

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

describe('설명서 원본', () => {
  it('기능 문서마다 네 칸이 있다', () => {
    const features = GUIDE_DOCS.filter((d) => d.kind === 'feature');
    expect(features.length).toBeGreaterThanOrEqual(16);
    for (const d of features) {
      const heads = [...d.body.matchAll(/^## (.+)$/gm)].map((m) => m[1]);
      expect(heads, d.slug).toEqual(['무엇을 하나', '누구에게 좋은가', '어떻게 쓰나', '화면 캡처']);
    }
  });
});

describe('HelpTab', () => {
  it('링크의 doc으로 그 문서를 바로 열고 캡처를 보여 준다', () => {
    render(<HelpTab initialDoc="overlap" />);
    const article = screen.getByRole('article', { name: '겹침 경고' });
    expect(within(article).getByRole('heading', { name: '무엇을 하나' })).toBeInTheDocument();
    expect(within(article).getAllByRole('img').length).toBeGreaterThan(0);
  });

  it('모르는 doc이면 처음 읽기를 연다', () => {
    render(<HelpTab initialDoc="nope" />);
    expect(screen.getByRole('article', { name: 'team-ai 설명서' })).toBeInTheDocument();
  });

  it('검색하면 맞는 기능만 남고, 눌러서 연다', () => {
    render(<HelpTab />);
    fireEvent.change(screen.getByLabelText('기능 찾기'), { target: { value: 'IntelliJ IDEA' } });
    const nav = screen.getByRole('navigation', { name: '도움말 목록' });
    expect(within(nav).queryByRole('button', { name: /계획판과 카드 대화/ })).not.toBeInTheDocument();
    fireEvent.click(within(nav).getByRole('button', { name: /IntelliJ 확장/ }));
    expect(screen.getByRole('article', { name: 'IntelliJ 확장' })).toBeInTheDocument();
  });

  it('문서 속 다른 문서 링크로 옮겨 간다', () => {
    render(<HelpTab initialDoc="index" />);
    fireEvent.click(screen.getByRole('link', { name: '문제 해결' }));
    expect(screen.getByRole('article', { name: '문제 해결' })).toBeInTheDocument();
  });

  it('자료실 목록의 이름·버전·크기·체크섬을 보여 준다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(json({
      items: [
        { file: 'team-ai-intellij-latest.zip', name: 'IntelliJ 확장 (최신)', version: '0.2.0', size: 2048, sha256: sha,
          checksumFile: 'team-ai-intellij-latest.zip.sha256', description: '설치해요' },
        { file: '../etc/passwd', name: '나쁜 항목', size: 1, sha256: sha },
      ],
    }));
    vi.stubGlobal('fetch', fetchMock);
    render(<HelpTab initialDoc="library" />);
    const list = await screen.findByRole('list', { name: '내려받기 목록' });
    expect(fetchMock).toHaveBeenCalledWith('/downloads/index.json', expect.anything());
    expect(within(list).getByText('IntelliJ 확장 (최신)')).toBeInTheDocument();
    expect(within(list).getByText('버전 0.2.0')).toBeInTheDocument();
    expect(within(list).getByText('2.0 KB')).toBeInTheDocument();
    expect(within(list).getByText(sha)).toBeInTheDocument();
    expect(within(list).getByRole('link', { name: '체크섬 파일' })).toHaveAttribute('href', '/downloads/team-ai-intellij-latest.zip.sha256');
    expect(within(list).queryByText('나쁜 항목')).not.toBeInTheDocument();
  });

  it('목록 파일이 없으면 안내한다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('not found', { status: 404 })));
    render(<HelpTab initialDoc="library" />);
    expect(await screen.findByText(/자료실 목록이 아직 없어요/)).toBeInTheDocument();
  });

  it('목록 대신 HTML이 오면(개발 서버) 없다고 안내한다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('<html></html>', { status: 200, headers: { 'Content-Type': 'text/html' } })));
    render(<HelpTab initialDoc="library" />);
    await waitFor(() => expect(screen.getByText(/자료실 목록이 아직 없어요/)).toBeInTheDocument());
  });
});

describe('Markdown 렌더링 안전', () => {
  it('원문 HTML은 요소가 아니라 글자로 보인다', () => {
    const { container } = render(<Markdown source={'<script>alert(1)</script>\n\n<img src=x onerror=alert(1)>'} />);
    expect(container.querySelector('script')).toBeNull();
    expect(container.querySelector('img')).toBeNull();
    expect(container.textContent).toContain('<script>alert(1)</script>');
  });

  it('위험한 주소의 링크와 그림은 살리지 않는다', () => {
    const { container } = render(
      <Markdown source={'[눌러](javascript:alert(1)) [데이터](data:text/html,x) ![그림](https://evil.example/x.png)'} resolveImage={() => null} />,
    );
    expect(container.querySelector('a')).toBeNull();
    expect(container.querySelector('img')).toBeNull();
    expect(container.textContent).toContain('눌러');
  });

  it('허용하는 링크 종류', () => {
    expect(classifyLink('https://git-scm.com/downloads')?.kind).toBe('external');
    expect(classifyLink('?tab=board')?.kind).toBe('app');
    expect(classifyLink('features/05-overlap.md')).toEqual({ kind: 'doc', value: 'overlap' });
    expect(classifyLink('javascript:alert(1)')).toBeNull();
    expect(classifyLink('//evil.example')).toBeNull();
  });

  it('바깥 링크는 새 창과 noopener로 연다', () => {
    render(<Markdown source="[깃](https://git-scm.com)" />);
    const a = screen.getByRole('link', { name: '깃' });
    expect(a).toHaveAttribute('target', '_blank');
    expect(a.getAttribute('rel')).toContain('noopener');
  });
});

describe('parseLibrary', () => {
  it('모양이 틀리면 오류', () => {
    expect(() => parseLibrary({})).toThrow();
  });
});
