# team-ai 디자인 규칙

모든 화면과 부품은 이 문서의 디자인 값과 공통 부품만 사용한다. 임의의 hex 색, 글자 크기, 간격, 모서리 값을 하드코딩하지 않는다.

## 1. 디자인 값과 화면 방향

- **화면 방향:** 개발 도구형(Linear·GitHub 느낌). 정보가 촘촘하고 왼쪽에 메뉴(`AppShell`)가 있다.
- **기본 화면:** 밝은 화면(`:root`)이 기본이다. 어두운 화면(`.dark`)은 메뉴에서 전환하며, 새 화면은 **밝은 화면과 어두운 화면 모두에서 확인**한다.
- **글꼴:** GitHub(Primer) 시스템 글꼴을 사용한다. 웹 글꼴은 내려받지 않는다.
  - 본문(`--font-sans`): `-apple-system, BlinkMacSystemFont, "Segoe UI", "Noto Sans", Helvetica, Arial, "Apple SD Gothic Neo", "Malgun Gothic", sans-serif, "Apple Color Emoji", "Segoe UI Emoji"`
  - 고정폭(`--font-mono`): `ui-monospace, SFMono-Regular, "SF Mono", Menlo, Consolas, "Liberation Mono", monospace` — **파일 경로, 카드·티켓 번호, 명령어**는 반드시 고정폭(`font-mono` 또는 `code`)으로 표시한다.
- **글자 크기·간격·모서리:** [`web/src/index.css`](../web/src/index.css)의 `@theme inline` 변수(`--text-xs`~`--text-2xl`, `--spacing: 0.25rem`, `--radius: 6px`)와 Tailwind 유틸리티만 사용한다.
- **색:** `bg-background`, `text-foreground`, `bg-card`, `text-muted-foreground`, `border-border`, `bg-primary`, `text-destructive`, `bg-sidebar` 등 CSS 변수에 연결된 시맨틱 토큰만 사용한다.

## 2. 공통 부품

- **레이아웃:** `AppShell`(`web/src/components/AppShell.tsx`)을 사용해 왼쪽 메뉴와 본문을 구성한다. 좁은 화면에서는 메뉴가 위로 쌓인다.
- **기본 UI 부품:** `web/src/components/ui/`에 있는 shadcn/ui 부품(버튼, 입력칸, 라벨, 카드, 배지, 표, 경고, 토글 그룹, 드롭다운 메뉴, 구분선, 빈 화면/로딩 표시 등)을 재사용한다.
- **상태 배지:** `StatusBadge`(`web/src/components/StatusBadge.tsx`)
- **경고·결과 표시:** `SignalNotice`(`web/src/components/SignalNotice.tsx`)

### 카드 상태 4가지 (`StatusBadge`)

| 상태 (`CardStatus`) | 표시 글자 | 아이콘 (`lucide-react`) | 색 토큰 |
| :--- | :--- | :--- | :--- |
| `todo` | 할 일 | `Circle` | `text-status-todo bg-status-todo-bg` |
| `in-progress` | 진행 중 | `CircleDot` | `text-status-in-progress bg-status-in-progress-bg` |
| `in-review` | 리뷰 중 | `Eye` | `text-status-in-review bg-status-in-review-bg` |
| `done` | 완료 | `CircleCheck` | `text-status-done bg-status-done-bg` |

### 경고·결과 종류 (`SignalNotice`)

| 종류 (`SignalKind`) | 표시 글자 | 아이콘 (`lucide-react`) | 색 토큰 |
| :--- | :--- | :--- | :--- |
| `overlap` | 겹침 | `Layers` | `text-signal-overlap bg-signal-overlap-bg border-signal-overlap/40` |
| `blocked` | 막힘 | `Ban` | `text-signal-blocked bg-signal-blocked-bg border-signal-blocked/40` |
| `check-failed` | 검사 실패 | `CircleX` | `text-signal-check-failed bg-signal-check-failed-bg border-signal-check-failed/40` |
| `n-plus-one` | N+1 의심 | `Database` | `text-signal-n-plus-one bg-signal-n-plus-one-bg border-signal-n-plus-one/40` |
| `check-passed` | 검사 통과 | `CircleCheck` | `text-signal-check-passed bg-signal-check-passed-bg border-signal-check-passed/40` |
| `unapproved-rule-change` | 승인 안 된 규칙 변경 | `ShieldAlert` | `text-signal-unapproved-rule bg-signal-unapproved-rule-bg border-signal-unapproved-rule/40` |

## 3. 접근성

- **대비 4.5:1 이상:** 글자와 배경의 명도 대비는 4.5:1 이상을 유지한다.
- **색만으로 구분하지 않기:** 상태와 경고·결과는 반드시 **아이콘 + 글자 + 색**을 함께 사용한다.
