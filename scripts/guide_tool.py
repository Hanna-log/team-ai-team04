#!/usr/bin/env python3
"""docs/guide 설명서 원본으로 점검·묶음 MD·인쇄용 HTML을 만든다(표준 라이브러리만).

사용:
  python3 scripts/guide_tool.py check  <guide 폴더>
  python3 scripts/guide_tool.py bundle <guide 폴더> <출력 폴더> <버전>

bundle은 <출력>/team-ai-guide.md(그림 없이 한 파일)와 <출력>/team-ai-guide.html(그림 포함, PDF용)을 만든다.
웹 화면도 같은 원본을 쓴다(web/src/guide). 순서: index.md → features/NN-*.md → troubleshooting.md.
"""
import html
import os
import re
import shutil
import sys

SECTIONS = ["무엇을 하나", "누구에게 좋은가", "어떻게 쓰나", "화면 캡처"]
IMG = re.compile(r"!\[([^\]]*)\]\(([^)\s]+)\)")
LINK = re.compile(r"(?<!!)\[([^\]]+)\]\(([^)\s]+)\)")


def docs(guide):
    """(slug, 경로) 목록을 정해진 순서로 돌려준다."""
    out = [("index", os.path.join(guide, "index.md"))]
    feat = os.path.join(guide, "features")
    for name in sorted(os.listdir(feat)):
        if name.endswith(".md"):
            out.append((re.sub(r"^\d+-", "", name[:-3]), os.path.join(feat, name)))
    out.append(("troubleshooting", os.path.join(guide, "troubleshooting.md")))
    return out


def slug_of_link(target):
    """설명서 안 링크(…/NN-slug.md, troubleshooting.md)면 slug, 아니면 None."""
    if target.startswith(("http://", "https://", "?", "#")) or not target.endswith(".md"):
        return None
    return re.sub(r"^\d+-", "", os.path.basename(target)[:-3])


def check(guide):
    errors = []
    items = docs(guide)
    slugs = {s for s, _ in items}
    for slug, path in items:
        if not os.path.isfile(path):
            errors.append(f"{path}: 파일 없음")
            continue
        text = open(path, encoding="utf-8").read()
        if not text.startswith("# "):
            errors.append(f"{path}: 첫 줄이 '# 제목'이 아님")
        if "/features/" in path.replace(os.sep, "/"):
            heads = re.findall(r"^## (.+)$", text, re.M)
            if heads != SECTIONS:
                errors.append(f"{path}: 칸 순서가 {SECTIONS}가 아님 ({heads})")
        for _, src in IMG.findall(text):
            if not os.path.isfile(os.path.normpath(os.path.join(os.path.dirname(path), src))):
                errors.append(f"{path}: 캡처 없음 {src}")
        for _, target in LINK.findall(text):
            s = slug_of_link(target)
            if target.endswith(".md") and s not in slugs:
                errors.append(f"{path}: 깨진 링크 {target}")
            elif not target.endswith(".md") and not target.startswith(("http://", "https://", "?", "#")):
                errors.append(f"{path}: 알 수 없는 링크 {target}")
        if re.search(r"tai_[a-z]_[A-Za-z0-9]{6,}", text):
            errors.append(f"{path}: 실제 키처럼 보이는 값")
    for e in errors:
        print("FAIL " + e)
    print(f"설명서 점검: 문서 {len(items)}개, 문제 {len(errors)}개")
    return 1 if errors else 0


def bundle_md(items, version):
    parts = [f"<!-- team-ai 설명서 {version} · docs/guide에서 만든 파일이에요. 고칠 때는 원본을 고쳐요. -->\n"]
    for slug, path in items:
        text = open(path, encoding="utf-8").read().strip()
        text = IMG.sub(lambda m: f"_화면 캡처: {m.group(1)} (웹 '도움말·자료실'에서 볼 수 있어요)_", text)
        text = LINK.sub(lambda m: f"[{m.group(1)}](#{slug_of_link(m.group(2))})" if slug_of_link(m.group(2)) else m.group(0), text)
        if slug != "index":
            text = re.sub(r"^# ", "## ", re.sub(r"^## ", "### ", text, flags=re.M), count=1)
        parts.append(f'<a id="{slug}"></a>\n\n{text}\n')
    return "\n---\n\n".join(parts)


# ---- 인쇄용 HTML(작은 Markdown 변환기: 설명서에 쓰는 문법만) ----

def inline(text, base, out_dir):
    code = []

    def keep(m):
        code.append(m.group(1))
        return f"\x00{len(code) - 1}\x00"

    text = re.sub(r"`([^`]+)`", keep, text)
    text = html.escape(text, quote=True)

    def img(m):
        src = os.path.normpath(os.path.join(base, html.unescape(m.group(2))))
        name = os.path.basename(src)
        os.makedirs(os.path.join(out_dir, "images"), exist_ok=True)
        shutil.copyfile(src, os.path.join(out_dir, "images", name))
        return f'<figure><img src="images/{html.escape(name)}" alt="{m.group(1)}"><figcaption>{m.group(1)}</figcaption></figure>'

    def link(m):
        s = slug_of_link(html.unescape(m.group(2)))
        href = f"#{s}" if s else m.group(2)
        if not (s or href.startswith(("http://", "https://", "#"))):
            return m.group(1)
        return f'<a href="{href}">{m.group(1)}</a>'

    text = IMG.sub(img, text)
    text = LINK.sub(link, text)
    text = re.sub(r"\*\*([^*]+)\*\*", r"<strong>\1</strong>", text)
    text = re.sub(r"(?<![\w*])_([^_]+)_(?![\w*])", r"<em>\1</em>", text)
    return re.sub("\x00(\\d+)\x00", lambda m: f"<code>{html.escape(code[int(m.group(1))])}</code>", text)


def to_html(md, base, out_dir, shift):
    lines = md.split("\n")
    out, i, para = [], 0, []

    def flush():
        if para:
            out.append(f"<p>{inline(' '.join(para), base, out_dir)}</p>")
            para.clear()

    while i < len(lines):
        line = lines[i]
        stripped = line.strip()
        if stripped.startswith("```"):
            flush()
            i += 1
            buf = []
            while i < len(lines) and not lines[i].strip().startswith("```"):
                buf.append(lines[i].strip() if lines[i].startswith("   ") else lines[i])
                i += 1
            out.append(f"<pre><code>{html.escape(chr(10).join(buf))}</code></pre>")
        elif not stripped:
            flush()
        elif m := re.match(r"^(#{1,4}) (.+)$", stripped):
            flush()
            level = min(len(m.group(1)) + shift, 6)
            out.append(f"<h{level}>{inline(m.group(2), base, out_dir)}</h{level}>")
        elif stripped.startswith("> "):
            flush()
            out.append(f'<p class="lead">{inline(stripped[2:], base, out_dir)}</p>')
        elif stripped.startswith("|"):
            flush()
            rows = []
            while i < len(lines) and lines[i].strip().startswith("|"):
                cells = [c.strip() for c in lines[i].strip().strip("|").split("|")]
                if not all(re.fullmatch(r":?-+:?", c) for c in cells):
                    rows.append(cells)
                i += 1
            i -= 1
            head = "".join(f"<th>{inline(c, base, out_dir)}</th>" for c in rows[0])
            body = "".join("<tr>" + "".join(f"<td>{inline(c, base, out_dir)}</td>" for c in r) + "</tr>" for r in rows[1:])
            out.append(f"<table><thead><tr>{head}</tr></thead><tbody>{body}</tbody></table>")
        elif re.match(r"^(\d+\.|-) ", stripped) and not line.startswith("   "):
            flush()
            ordered = stripped[0].isdigit()
            items = []
            while i < len(lines):
                cur = lines[i]
                if re.match(r"^(\d+\.|-) ", cur):
                    items.append([re.sub(r"^(\d+\.|-) ", "", cur)])
                elif cur.startswith("   ") and cur.strip() and items:
                    items[-1].append(cur[3:])
                elif not cur.strip() and i + 1 < len(lines) and (lines[i + 1].startswith("   ") or re.match(r"^(\d+\.|-) ", lines[i + 1])):
                    items[-1].append("")
                else:
                    break
                i += 1
            i -= 1
            tag = "ol" if ordered else "ul"
            li = "".join(f"<li>{to_html(chr(10).join(it), base, out_dir, shift) if len(it) > 1 else inline(it[0], base, out_dir)}</li>" for it in items)
            out.append(f"<{tag}>{li}</{tag}>")
        else:
            para.append(stripped)
        i += 1
    flush()
    return "\n".join(out)


CSS = """
body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","Noto Sans","Apple SD Gothic Neo","Malgun Gothic",sans-serif;
color:#1f2328;line-height:1.6;font-size:11pt;margin:0}
h1{font-size:20pt;border-bottom:1px solid #d0d7de;padding-bottom:4pt}
h2{font-size:15pt;margin-top:18pt}h3{font-size:12pt}
code,pre{font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;font-size:9.5pt;background:#f6f8fa;border-radius:4px}
code{padding:1px 4px}pre{padding:8pt;white-space:pre-wrap}
table{border-collapse:collapse;font-size:9.5pt}th,td{border:1px solid #d0d7de;padding:3pt 6pt;text-align:left}
figure{margin:8pt 0;break-inside:avoid}img{max-width:100%;border:1px solid #d0d7de;border-radius:6px}
figcaption{font-size:9pt;color:#59636e}.lead{color:#59636e}
section{break-before:page}section:first-of-type{break-before:auto}
@page{size:A4;margin:16mm}
"""


def bundle(guide, out_dir, version):
    os.makedirs(out_dir, exist_ok=True)
    items = docs(guide)
    with open(os.path.join(out_dir, "team-ai-guide.md"), "w", encoding="utf-8") as f:
        f.write(bundle_md(items, version))
    sections = []
    for slug, path in items:
        md = open(path, encoding="utf-8").read()
        sections.append(f'<section id="{slug}">{to_html(md, os.path.dirname(path), out_dir, 0)}</section>')
    page = (f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>team-ai 설명서 {html.escape(version)}</title>'
            f"<style>{CSS}</style></head><body>{''.join(sections)}"
            f'<p class="lead">버전 {html.escape(version)}</p></body></html>')
    with open(os.path.join(out_dir, "team-ai-guide.html"), "w", encoding="utf-8") as f:
        f.write(page)
    return 0


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "check":
        sys.exit(check(sys.argv[2]))
    if len(sys.argv) == 5 and sys.argv[1] == "bundle":
        sys.exit(bundle(sys.argv[2], sys.argv[3], sys.argv[4]))
    print(__doc__, file=sys.stderr)
    sys.exit(2)
