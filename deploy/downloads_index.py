#!/usr/bin/env python3
"""내려받기 폴더의 파일마다 `<파일>.sha256`을 만들고 자료실 목록 index.json을 쓴다(표준 라이브러리만).

사용: python3 deploy/downloads_index.py <폴더> [--guide-version V] [--templates-version V]
웹 '도움말·자료실'이 /downloads/index.json을 읽는다. 체크섬 파일은 파일 이름만 적어 `shasum -a 256 -c`로 확인된다.
"""
import argparse
import datetime
import hashlib
import json
import os
import re

INTELLIJ = re.compile(r"^team-ai-intellij-([\w.\-]+)\.zip$")

KNOWN = {
    "team-ai-intellij-latest.zip": ("IntelliJ 확장 (최신)", "intellij",
                                    "IntelliJ IDEA 2025.3 이상에서 겹침 경고와 고치는 중인 파일을 보여 줘요. Settings → Plugins → Install Plugin from Disk…로 설치해요."),
    "team-ai-guide.pdf": ("설명서 PDF", "guide", "웹 도움말과 같은 내용을 인쇄하기 좋게 묶었어요."),
    "team-ai-guide.md": ("설명서 MD (한 파일)", "guide", "웹 도움말과 같은 내용을 Markdown 한 파일로 묶었어요."),
    "teamai-pr-summary.yml": ("GitHub Action: PR 요약", "templates",
                              "PR에 카드의 AI 세션 요약을 코멘트로 붙여요. 연동 키가 필요해요."),
    "teamai-review-sync.yml": ("GitHub Action: 리뷰 보내기", "templates",
                               "PR 리뷰를 카드 대화와 다음 AI 세션 '고칠 것'으로 보내요. 연동 키가 필요해요."),
    "teamai-arch-check.yml": ("GitHub Action: 아키텍처 검사 (예시)", "templates",
                              "예시 패키지(com.example.app)로 만든 파일이에요. 실제 파일은 arch_check.py가 팀 패키지로 만들어요."),
}
ORDER = ["team-ai-intellij-latest.zip", "team-ai-guide.pdf", "team-ai-guide.md",
         "teamai-pr-summary.yml", "teamai-review-sync.yml", "teamai-arch-check.yml"]


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()


def build(folder, versions):
    names = sorted(n for n in os.listdir(folder)
                   if os.path.isfile(os.path.join(folder, n)) and not os.path.islink(os.path.join(folder, n))
                   and not n.endswith(".sha256") and n != "index.json" and not n.startswith("."))
    intellij = [m.group(1) for n in names if (m := INTELLIJ.match(n)) and m.group(1) != "latest"]
    versions = dict(versions, intellij=intellij[-1] if intellij else None)
    items = []
    for name in names:
        path = os.path.join(folder, name)
        digest = sha256(path)
        with open(path + ".sha256", "w", encoding="utf-8") as f:
            f.write(f"{digest}  {name}\n")
        m = INTELLIJ.match(name)
        if name in KNOWN:
            title, kind, desc = KNOWN[name]
            version = versions.get(kind)
        elif m:
            title, desc, version = f"IntelliJ 확장 {m.group(1)}", "버전을 고정해서 받고 싶을 때 써요.", m.group(1)
        else:
            title, desc, version = name, "", None
        items.append({"file": name, "name": title, "version": version, "size": os.path.getsize(path),
                      "sha256": digest, "checksumFile": name + ".sha256", "description": desc})
    items.sort(key=lambda i: (ORDER.index(i["file"]) if i["file"] in ORDER else len(ORDER), i["file"]))
    index = {"generatedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"), "items": items}
    with open(os.path.join(folder, "index.json"), "w", encoding="utf-8") as f:
        json.dump(index, f, ensure_ascii=False, indent=2)
        f.write("\n")
    return items


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("folder")
    p.add_argument("--guide-version")
    p.add_argument("--templates-version")
    a = p.parse_args()
    for item in build(a.folder, {"guide": a.guide_version or None, "templates": a.templates_version or None}):
        print(f"  {item['file']} ({item['size']} B)")
