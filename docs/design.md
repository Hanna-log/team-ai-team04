# team-ai 디자인 규칙

모든 화면과 부품은 이 문서의 디자인 값과 공통 부품만 사용한다. 임의의 hex 색, 글자 크기, 간격, 모서리 값을 하드코딩하지 않는다. 값은 [`web/src/index.css`](../web/src/index.css)의 `:root`(밝은 화면)·`.dark`(어두운 화면)·`@theme inline`에 있고 아래 표와 같아야 한다. 출발점은 홈 화면 시안 C(2026-12-01 오너 결정)의 `.mc`/`.mc.dark` 값이다.

## 0. 토큰 표

### 회색 단계와 강조 색

| 역할 | 토큰(Tailwind) | 밝은 화면 | 어두운 화면 | 쓰는 곳 |
| :--- | :--- | :--- | :--- | :--- |
| 바탕 | `bg-background` | `#f7f8fa` | `#0c0e13` | 페이지 바탕 |
| 면 | `bg-card` `bg-popover` | `#ffffff` | `#13161d` | 구역 상자, 위 메뉴, 창 |
| 옅은 면 | `bg-muted` `bg-secondary` | `#f2f4f7` | `#1a1e27` | 날짜 띠, 지금 메뉴, 도구 표시 |
| 올린 면 | `bg-accent` | `#f0f2f5` | `#1d222c` | 마우스를 올린 줄·단추 |
| 선 | `border-border` | `#e4e7ec` | `#262b36` | 구역 테두리, 줄 사이 |
| 진한 선 | `border-input` | `#d0d5dd` | `#353c4a` | 입력 칸, 꺼진 접속 점 |
| 글자 1 | `text-foreground` | `#101828` | `#eef0f4` | 제목, 본문 |
| 글자 2 | `text-foreground-2` | `#475467` | `#b1b8c5` | 메뉴, 보조 본문 |
| 글자 3 | `text-muted-foreground` | `#5d6677` | `#8f98a8` | 시간, 메타 정보(가장 옅은 글자) |
| 진한 단추 | `bg-primary` / `text-primary-foreground` | `#101828` / `#ffffff` | `#eef0f4` / `#0c0e13` | 새 카드 같은 주 동작, 고른 칩 |
| **강조 색(하나)** | `text-emphasis` `ring` | `#2e5bd6` | `#8aa8ff` | 키보드 포커스 테두리, 링크, 진행 중 상태 |
| 접속 점 | `bg-live` | `#12a150` | `#4ade80` | 지금 작업 중 점(글자와 함께) |
| 위험 | `text-destructive` | `#b42318` | `#fca5a5` | 오류 문구 |

### 상태·신호 색 (글자 · 바탕 · 테두리)

| 신호 | 토큰 | 밝은 화면 | 어두운 화면 | 쓰는 곳 |
| :--- | :--- | :--- | :--- | :--- |
| 겹침 | `signal-overlap` | `#93370d` · `#fff6ed` · `#f9c28b` | `#fdba74` · `#2a1a0e` · `#6b3b18` | 겹침 한 줄, 겹침 표시 |
| 규칙 | `signal-unapproved-rule` | `#7a4d05` · `#fffaeb` · `#f5d16b` | `#f7d774` · `#241f0c` · `#5e4e14` | 규칙 승인 대기, 메뉴 숫자 |
| 실패 | `signal-check-failed` (`signal-blocked` 같은 값) | `#9f1c1c` · `#fef3f2` · `#f6b8b3` | `#fca5a5` · `#2b1417` · `#63242b` | 검사·테스트 실패, 막힘 |
| 통과 | `signal-check-passed` | `#126b3a` · `#ecfdf3` · `#9ee2b8` | `#86efac` · `#10241a` · `#225435` | 완료, 검사 통과 |
| 맥락 | `signal-context` | `#3a3fa8` · `#f2f3ff` · `#c7caf7` | `#b9bdff` · `#1b1d36` · `#3a3f7a` | 인수인계, 다음 AI 세션에 넘어갈 것, 직접 작업 도구 |
| N+1 의심 | `signal-n-plus-one` | `#99286e` · `#ffeff7` | `#ff9bce` · `#3a1229` | N+1 의심 표시 |

카드 상태 4가지는 할 일(글자 2 · 옅은 면), 진행 중(강조 색 `#2e5bd6` · `#eef3ff` / `#8aa8ff` · `#16213f`), 리뷰 중(`#6639ba` · `#f6f0ff` / `#d2a8ff` · `#2b1d47`), 완료(통과 색)를 쓴다.

### 사람별 색 8개

| 번호 | 토큰 | 값(밝은·어두운 같음) |
| :--- | :--- | :--- |
| 1 | `bg-person-1` | `#2e5bd6` |
| 2 | `bg-person-2` | `#6941c6` |
| 3 | `bg-person-3` | `#b54708` |
| 4 | `bg-person-4` | `#0e7c6b` |
| 5 | `bg-person-5` | `#c11574` |
| 6 | `bg-person-6` | `#3b7c0f` |
| 7 | `bg-person-7` | `#0e7090` |
| 8 | `bg-person-8` | `#475467` |

- **이름 → 색 고정 규칙:** 이름 글자(UTF-16 코드 단위) 값을 모두 더해 8로 나눈 나머지 + 1이 색 번호다(`personColorIndex`, `web/src/components/Avatar.tsx`). 같은 이름은 어느 화면·어느 팀원 브라우저에서나 같은 색이다. 순서를 바꾸면 모든 사람의 색이 바뀌므로 바꾸지 않는다.
- 아바타 글자는 이름 끝 두 글자(김예준 → 예준), 작은 아바타는 그 첫 글자다. 아바타 옆에는 늘 이름 글자를 함께 둬서 색만으로 사람을 구분하지 않는다.
- 여덟 색 모두 흰 글자와 4.5:1 이상이다(5.1~7.7).

### 글자 크기 5단계

| 단계 | 토큰 | 크기 / 줄 높이 | 쓰는 곳 |
| :--- | :--- | :--- | :--- |
| xs | `text-xs` | 11px / 16px | 배지 안 글자, 숫자 칩, kbd처럼 짧은 표시만(문장·메타 줄에는 쓰지 않음) |
| sm | `text-sm` | 12px / 18px | 메타 줄(누가·언제·파일 수), 구역 머리 한 줄, 날짜 띠, 작은 단추, 파일 경로 |
| base | `text-base` | 13px / 20px | 본문(기본) |
| lg | `text-lg` | 15px / 22px | 화면 안 소제목 |
| xl | `text-xl` | 18px / 26px | 화면 제목(인사 줄) |

`text-2xl`(22px)은 옛 화면 호환용이고 새 화면에서는 쓰지 않는다. `text-2xs`(10px / 14px)는 작은 아바타(16·22px) 안 글자 전용이다. 읽는 글자는 12px보다 작게 쓰지 않는다(2026-12-01 Impeccable 점검 뒤 메타 11px → 12px, 아바타 9px → 10px).

### 간격과 모서리

- **간격:** 4px 단위(`--spacing: 0.25rem`). 구역 사이 16px(`gap-4`), 상자 안 여백 12~14px(`px-3`~`px-3.5`), 줄 높이 단추 32px(`h-8`).
- **모서리:** `--radius: 6px`. `rounded-sm` 4px(코드·kbd), `rounded-md` 6px(단추·입력 칸), `rounded-lg` 8px(구역 상자), `rounded-full`(배지·칩·아바타).

## 1. 화면 방향과 글꼴

- **화면 방향:** 개발 도구형(Linear·GitHub 느낌). 정보가 촘촘하고 **위 가로 메뉴**(`AppShell`)가 있다. 같은 무게의 테두리 상자를 줄줄이 쌓지 않고, 구역 하나에 테두리 하나, 그 안은 줄 사이 선으로 나눈다.
- **기본 화면:** 밝은 화면(`:root`)이 기본이다. 어두운 화면(`.dark`)은 위 메뉴의 밝기 단추로 전환하며, 새 화면은 **밝은 화면과 어두운 화면 모두에서 확인**한다.
- **글꼴(2026-12-01 결정, 11/24의 시스템 글꼴 결정을 바꿈):** 한글은 **Pretendard**, 숫자·코드는 **JetBrains Mono**를 저장소에서 직접 내려준다([ADR 0016](adr/0016-self-hosted-fonts.md)).
  - 이유: 시스템 글꼴은 운영체제마다 한글 모양과 굵기가 달라 같은 화면이 팀원마다 다르게 보였고, 숫자 폭이 들쭉날쭉해 시간·카드 번호 열이 맞지 않았다. Pretendard는 한글·영문 무게가 고르고, JetBrains Mono는 파일 경로와 숫자를 고정폭으로 맞춘다.
  - 본문(`--font-sans`): `"Pretendard Variable", Pretendard, -apple-system, BlinkMacSystemFont, "Apple SD Gothic Neo", "Malgun Gothic", "Segoe UI", sans-serif`
  - 고정폭(`--font-mono`): `"JetBrains Mono Variable", "Pretendard Variable", ui-monospace, SFMono-Regular, Menlo, Consolas, monospace` — 한글이 섞인 경로도 Pretendard로 이어진다.
  - **파일 경로, 카드·티켓 번호, 명령어, 시간**은 반드시 고정폭(`font-mono` 또는 `code`)으로 표시한다.
  - 외부 CDN은 쓰지 않는다(CSP `font-src 'self'`).

## 2. 화면 규칙

- **설명 글은 빈 화면과 도움말로:** 화면 위에 긴 회색 설명 문단을 두지 않는다. 처음 쓰는 사람에게 필요한 안내는 그 구역이 비었을 때의 빈 화면(`EmptyState`)과 자료실(`docs/guide/`)에 쓴다. 구역 머리에는 한 줄 메타("처리하면 사라져요")까지만 둔다.
- **겹침은 한 곳에만:** 겹침은 홈 화면 '지금 작업 중' 위 **한 줄**에 모은다. 사람·카드마다 같은 겹침 경고를 반복하지 않고, 그 밖의 곳에는 작은 `겹침` 표시만 붙인다. 겹침 파일별 자세한 목록은 '지금 작업 중'의 파일별 보기에 있다.
- **아이콘 + 글자 + 색:** 상태와 신호는 반드시 셋을 함께 쓴다. 색만, 아이콘만으로 뜻을 전하지 않는다(접속 점도 '작업 중'·'쉬는 중' 글자와 함께).
- **키보드 포커스 표시:** 모든 조작 요소는 키보드로 닿고, 포커스가 강조 색 2px 테두리(`:focus-visible`)로 보인다. 펼치는 줄은 `button` + `aria-expanded`, 거르기 칩은 `aria-pressed`, 지금 메뉴는 `aria-current="page"`를 쓴다.
- **단축키:** `⌘K`(맥)·`Ctrl K` 빠른 이동 창, `C` 새 카드. 한 글자 단축키는 입력 칸·편집 영역 안에서는 동작하지 않고, 설정과 `⌘K` 창에서 끌 수 있으며 브라우저에 기억한다(WCAG 2.1.4). 보이는 글자가 있는 단추에 다른 `aria-label`을 붙이지 않는다; 붙여야 하면 보이는 글자를 그대로 담는다(WCAG 2.5.3).
- **줄마다 동작 하나:** 목록 줄의 단추는 하나만 둔다(나에게 온 것: 답장·받기·보고 승인).

## 3. 공통 부품

- **레이아웃:** `AppShell`(`web/src/components/AppShell.tsx`) — 위 가로 메뉴(오늘·계획판·팀 기록·공용 규칙·자료실·설정)와 본문. 좁은 화면(768px 미만)에서는 메뉴가 '메뉴' 단추 아래로 접힌다. 설정은 팀·키 관리, 기록 연결 확인, 시작하기, 감사 기록(팀 키로 들어왔을 때만)을 묶는다.
- **빠른 이동:** `CommandPalette`(`web/src/components/CommandPalette.tsx`)
- **아바타:** `Avatar`(`web/src/components/Avatar.tsx`) — 사람별 색과 접속 점.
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
| `overlap` | 겹침 | `Layers` | `text-signal-overlap bg-signal-overlap-bg border-signal-overlap-border` |
| `blocked` | 막힘 | `Ban` | `text-signal-blocked bg-signal-blocked-bg border-signal-blocked/40` |
| `check-failed` | 검사 실패 | `CircleX` | `text-signal-check-failed bg-signal-check-failed-bg border-signal-check-failed-border` |
| `n-plus-one` | N+1 의심 | `Database` | `text-signal-n-plus-one bg-signal-n-plus-one-bg border-signal-n-plus-one/40` |
| `check-passed` | 검사 통과 | `CircleCheck` | `text-signal-check-passed bg-signal-check-passed-bg border-signal-check-passed-border` |
| `unapproved-rule-change` | 승인 안 된 규칙 변경 | `ShieldAlert` | `text-signal-unapproved-rule bg-signal-unapproved-rule-bg border-signal-unapproved-rule-border` |

홈 화면 안의 작은 표시(@부름 `AtSign`, 인수인계 `Handshake`, 커밋 `GitCommit` 등)도 같은 신호 색과 아이콘 + 글자를 쓴다.

## 4. 접근성

- **대비 4.5:1 이상:** 글자와 배경의 명도 대비는 4.5:1 이상을 유지한다. 토큰 표의 글자·바탕 짝은 모두 확인했다(가장 낮은 짝: 밝은 화면 진행 중 `#2e5bd6`/`#eef3ff` 5.27, 글자 3 `#5d6677`/옅은 면 5.25, 사람별 색 4번 5.10).
- **색만으로 구분하지 않기:** 상태와 경고·결과는 반드시 **아이콘 + 글자 + 색**을 함께 사용한다.
- **키보드:** 모든 동작은 키보드로 할 수 있고 포커스가 보인다(2절).
