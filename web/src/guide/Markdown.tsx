import type { ReactNode } from 'react';
import { slugOf } from './content';

/**
 * 설명서용 작은 Markdown 렌더러. HTML 문자열을 만들지 않고 React 요소만 만든다(innerHTML 없음).
 * 원문 속 HTML은 글자 그대로 보이고, 링크는 http(s)·`?tab=`·설명서 문서(.md)만 살린다.
 * 다루는 문법: 제목, 문단, 목록(번호·점, 들여쓴 이어지는 줄·코드), 표, 코드 블록, 인용 한 줄, `코드`, **굵게**, _기울임_, 링크, 그림.
 */

export interface MarkdownProps {
  source: string;
  /** 설명서 문서 링크를 누르면 부른다. */
  onOpenDoc?: (slug: string) => void;
  /** 그림 경로를 실제 주소로 바꾼다. null이면 그림 대신 설명 글을 보인다. */
  resolveImage?: (src: string) => string | null;
}

type Ctx = Required<Pick<MarkdownProps, 'resolveImage'>> & Pick<MarkdownProps, 'onOpenDoc'>;

const INLINE = /`([^`]+)`|!\[([^\]]*)\]\(([^)\s]+)\)|\[([^\]]+)\]\(([^)\s]+)\)|\*\*([^*]+)\*\*|(?<![\w*])_([^_]+)_(?![\w*])/g;

/** 안전한 링크면 종류를 돌려준다. */
export function classifyLink(target: string): { kind: 'external' | 'app' | 'doc'; value: string } | null {
  const t = target.trim();
  if (/^https?:\/\/[^\s]+$/i.test(t)) return { kind: 'external', value: t };
  if (/^\?tab=[\w-]+(&[\w-]+=[\w.-]*)*$/.test(t)) return { kind: 'app', value: t };
  if (/^(\.\.?\/)?([\w-]+\/)?[\w-]+\.md$/.test(t)) return { kind: 'doc', value: slugOf(t) };
  return null;
}

function renderInline(text: string, ctx: Ctx, keyBase: string): ReactNode[] {
  const out: ReactNode[] = [];
  let last = 0;
  let n = 0;
  for (const m of text.matchAll(INLINE)) {
    const idx = m.index ?? 0;
    if (idx > last) out.push(text.slice(last, idx));
    const key = `${keyBase}-${n++}`;
    if (m[1] !== undefined) {
      out.push(<code key={key} className="rounded bg-muted px-1 py-0.5 font-mono text-sm">{m[1]}</code>);
    } else if (m[3] !== undefined) {
      const url = ctx.resolveImage(m[3]);
      out.push(
        url ? (
          <figure key={key} className="my-3 flex flex-col gap-1">
            <img src={url} alt={m[2]} loading="lazy" className="max-w-full rounded-md border border-border" />
            <figcaption className="text-sm text-muted-foreground">{m[2]}</figcaption>
          </figure>
        ) : (
          <span key={key} className="text-muted-foreground">[그림: {m[2]}]</span>
        ),
      );
    } else if (m[5] !== undefined) {
      const link = classifyLink(m[5]);
      const label = renderInline(m[4], ctx, key);
      if (!link) {
        out.push(<span key={key}>{label}</span>);
      } else if (link.kind === 'external') {
        out.push(
          <a key={key} href={link.value} target="_blank" rel="noreferrer noopener" className="text-primary underline">
            {label}
          </a>,
        );
      } else if (link.kind === 'doc') {
        out.push(
          <a
            key={key}
            href={`?tab=help&doc=${encodeURIComponent(link.value)}`}
            className="text-primary underline"
            onClick={(e) => {
              if (!ctx.onOpenDoc) return;
              e.preventDefault();
              ctx.onOpenDoc(link.value);
            }}
          >
            {label}
          </a>,
        );
      } else {
        out.push(<a key={key} href={link.value} className="text-primary underline">{label}</a>);
      }
    } else if (m[6] !== undefined) {
      out.push(<strong key={key} className="font-semibold">{renderInline(m[6], ctx, key)}</strong>);
    } else if (m[7] !== undefined) {
      out.push(<em key={key}>{renderInline(m[7], ctx, key)}</em>);
    }
    last = idx + m[0].length;
  }
  if (last < text.length) out.push(text.slice(last));
  return out;
}

const LIST_ITEM = /^(\d+\.|-) /;

function renderBlocks(source: string, ctx: Ctx, keyBase: string): ReactNode[] {
  const lines = source.replace(/\r\n/g, '\n').split('\n');
  const out: ReactNode[] = [];
  let para: string[] = [];
  let k = 0;
  const key = () => `${keyBase}.${k++}`;
  const flush = () => {
    if (!para.length) return;
    const kk = key();
    const text = para.join(' ');
    // 그림만 있는 문단은 <p> 없이 둔다(figure는 p 안에 둘 수 없다).
    if (/^!\[[^\]]*\]\([^)\s]+\)$/.test(text)) out.push(<div key={kk}>{renderInline(text, ctx, kk)}</div>);
    else out.push(<p key={kk} className="leading-relaxed">{renderInline(text, ctx, kk)}</p>);
    para = [];
  };

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    const s = line.trim();
    if (s.startsWith('```')) {
      flush();
      const buf: string[] = [];
      for (i++; i < lines.length && !lines[i].trim().startsWith('```'); i++) {
        buf.push(lines[i].startsWith('   ') ? lines[i].trim() : lines[i]);
      }
      out.push(
        <pre key={key()} className="overflow-x-auto rounded-md bg-muted p-3 font-mono text-sm">
          <code>{buf.join('\n')}</code>
        </pre>,
      );
    } else if (!s) {
      flush();
    } else if (/^#{1,4} /.test(s)) {
      flush();
      const level = s.indexOf(' ');
      const text = s.slice(level + 1);
      const kk = key();
      const content = renderInline(text, ctx, kk);
      if (level <= 1) out.push(<h2 key={kk} className="text-xl font-semibold">{content}</h2>);
      else if (level === 2) out.push(<h3 key={kk} className="mt-2 border-b border-border pb-1 text-lg font-semibold">{content}</h3>);
      else out.push(<h4 key={kk} className="text-base font-semibold">{content}</h4>);
    } else if (s.startsWith('> ')) {
      flush();
      const kk = key();
      out.push(<p key={kk} className="text-muted-foreground">{renderInline(s.slice(2), ctx, kk)}</p>);
    } else if (s.startsWith('|')) {
      flush();
      const rows: string[][] = [];
      for (; i < lines.length && lines[i].trim().startsWith('|'); i++) {
        const cells = lines[i].trim().replace(/^\||\|$/g, '').split('|').map((c) => c.trim());
        if (!cells.every((c) => /^:?-+:?$/.test(c))) rows.push(cells);
      }
      i--;
      const kk = key();
      const [head, ...body] = rows;
      out.push(
        <div key={kk} className="overflow-x-auto">
          <table className="w-full border-collapse text-sm">
            <thead>
              <tr>{head.map((c, j) => <th key={j} className="border border-border bg-muted px-2 py-1 text-left font-semibold">{renderInline(c, ctx, `${kk}h${j}`)}</th>)}</tr>
            </thead>
            <tbody>
              {body.map((r, ri) => (
                <tr key={ri}>{r.map((c, j) => <td key={j} className="border border-border px-2 py-1 align-top">{renderInline(c, ctx, `${kk}r${ri}c${j}`)}</td>)}</tr>
              ))}
            </tbody>
          </table>
        </div>,
      );
    } else if (LIST_ITEM.test(s) && !line.startsWith('   ')) {
      flush();
      const ordered = /^\d/.test(s);
      const items: string[][] = [];
      for (; i < lines.length; i++) {
        const cur = lines[i];
        if (LIST_ITEM.test(cur)) items.push([cur.replace(LIST_ITEM, '')]);
        else if (cur.startsWith('   ') && cur.trim() && items.length) items[items.length - 1].push(cur.slice(3));
        else if (!cur.trim() && i + 1 < lines.length && (lines[i + 1].startsWith('   ') || LIST_ITEM.test(lines[i + 1])) && items.length)
          items[items.length - 1].push('');
        else break;
      }
      i--;
      const kk = key();
      const lis = items.map((it, j) => (
        <li key={j} className="space-y-2">
          {it.length > 1 ? renderBlocks(it.join('\n'), ctx, `${kk}-${j}`) : renderInline(it[0], ctx, `${kk}-${j}`)}
        </li>
      ));
      out.push(
        ordered
          ? <ol key={kk} className="ml-5 flex list-decimal flex-col gap-1">{lis}</ol>
          : <ul key={kk} className="ml-5 flex list-disc flex-col gap-1">{lis}</ul>,
      );
    } else {
      para.push(s);
    }
  }
  flush();
  return out;
}

export function Markdown({ source, onOpenDoc, resolveImage = () => null }: MarkdownProps) {
  return <div className="flex flex-col gap-3 text-base">{renderBlocks(source, { onOpenDoc, resolveImage }, 'md')}</div>;
}
