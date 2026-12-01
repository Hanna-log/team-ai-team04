# 0015. 설명서는 docs/guide 한 곳에 두고, PDF는 Chrome headless로 만든다

- 상태: 채택 (2026-12-01)

## 맥락
팀원용 설명서를 웹 '도움말·자료실' 화면, 내려받는 MD, PDF 세 가지로 보여 줘야 한다. 따로 쓰면 한쪽만 고쳐지는 일이 생긴다. 이 저장소는 새 큰 도구(pandoc, LaTeX, Puppeteer 등)를 들이지 않는다.

## 결정
- 원본은 `docs/guide/`의 Markdown이다(`index.md`, `features/NN-<slug>.md`, `troubleshooting.md`). 기능 문서는 '무엇을 하나 / 누구에게 좋은가 / 어떻게 쓰나 / 화면 캡처' 네 칸을 지키고, 캡처는 `docs/design/screenshots/`를 가리킨다.
- **웹:** Vite가 빌드할 때 원본을 문자열로 넣고(`import.meta.glob` `?raw`), 캡처는 이미지 자산으로 넣는다. 렌더러는 HTML을 쓰지 않고 React 요소만 만드는 작은 자체 변환기다. 원문의 HTML은 글자로 보이고, 링크는 `http(s)`·`?tab=`·설명서 문서만 살린다. 그래서 지금 CSP(`script-src 'self'`, 외부 리소스 없음)를 그대로 지키고 새 의존성(marked, DOMPurify)도 없다.
- **MD·PDF:** `scripts/build-guide.sh`가 `scripts/guide_tool.py`(파이썬 표준 라이브러리)로 원본을 점검하고, 한 파일 MD와 인쇄용 HTML을 만든 뒤, 이 컴퓨터에 이미 있는 Chrome·Chromium의 `--headless --print-to-pdf`로 PDF를 만든다.
- **자료실:** `deploy/deploy.sh`가 `/downloads/`에 올릴 파일(IntelliJ zip, Action 템플릿, 설명서 MD·PDF)을 모으고 `deploy/downloads_index.py`로 `.sha256`과 `index.json`(이름·버전·크기·SHA-256·설명)을 만든다. 웹은 `/downloads/index.json`만 읽는다.

## 결과
- 설명서를 고치면 웹은 다음 빌드에서, MD·PDF는 다음 `build-guide.sh`에서 바뀐다. 웹 이미지(web.Dockerfile)는 `docs/guide`와 캡처를 함께 복사한다.
- PDF는 배포하는 컴퓨터에 Chrome이 있어야 한다. 없으면 `TEAMAI_GUIDE_SKIP_PDF=1`로 MD만 올린다.
- 자체 변환기는 설명서에 쓰는 문법(제목, 문단, 목록, 표, 코드, 굵게·기울임, 링크, 그림, 인용 한 줄)만 다룬다. 새 문법을 쓰면 두 변환기와 점검 시험을 함께 고친다.
