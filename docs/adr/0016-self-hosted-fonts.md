# 0016. 글꼴은 Pretendard·JetBrains Mono를 npm 패키지로 넣어 같은 주소에서 내려준다

- 상태: 채택 (2026-12-01)
- 바꾸는 결정: 2026-11-24 "GitHub(Primer) 시스템 글꼴, 웹 글꼴 내려받지 않음"([디자인 규칙](../design.md) 1절)

## 맥락
오너가 홈 화면 시안 C를 고르며 글꼴을 한글 Pretendard, 숫자·코드 JetBrains Mono로 정했다. 시스템 글꼴은 운영체제마다 한글 모양·굵기가 달라 팀원마다 화면이 다르게 보였고, 숫자 폭이 들쭉날쭉해 시간·카드 번호 열이 맞지 않았다. 운영 CSP는 `font-src 'self'`라 외부 CDN(jsDelivr, Google Fonts)을 쓸 수 없다.

## 결정
- 두 글꼴을 정확한 버전의 npm 패키지로 넣는다: `pretendard` 1.3.9, `@fontsource-variable/jetbrains-mono` 5.3.0. `web/src/main.tsx`에서 CSS를 불러오면 Vite가 woff2를 빌드 결과(`dist/assets`)에 같은 주소 자산으로 넣는다. CSP는 바꾸지 않는다.
- Pretendard는 **dynamic subset**(`pretendardvariable-dynamic-subset.css`)을 쓴다. 가변 글꼴 하나를 `unicode-range`로 92조각에 나눠, 브라우저는 화면에 나온 글자가 든 조각만 받는다. 통짜 가변 woff2(약 2.0MB)는 쓰지 않는다.
- JetBrains Mono는 가변 글꼴의 똑바른 모양(`wght.css`, 언어별 6조각)만 넣는다. 기울임은 쓰지 않는다.
- woff2를 `web/public`에 직접 복사하지 않는 이유: 버전 고정·갱신을 `package.json` 한 곳에서 하고 저장소에 바이너리를 쌓지 않기 위해서다.

## 결과
- 내려받는 양: 홈 화면 첫 방문에 글꼴 11개, 약 291KB(Pretendard 조각 + JetBrains Mono 라틴)를 받는다. 이후에는 브라우저 캐시를 쓴다.
- 빌드 결과에는 Pretendard 92조각(약 3.0MB)과 JetBrains Mono 6조각(약 92KB)이 모두 들어가지만 쓰지 않는 조각은 받지 않는다. 웹 이미지 크기가 그만큼 는다.
- `npm install` 때 `pretendard` 패키지(풀면 약 98MB, 다른 형식 글꼴 포함)를 내려받는다. CI·개발 컴퓨터 디스크에 그만큼 든다.
- 글꼴을 못 받으면 `font-family` 뒤쪽의 시스템 글꼴로 보인다(`font-display: swap`).
- 라이선스: 둘 다 SIL Open Font License 1.1.

## 덧붙임: 홈 화면 묶음 API(`home` 모듈)
홈 화면은 지금 작업 중·겹침·카드·댓글·리뷰·규칙·세션을 한꺼번에 보여 준다. 화면이 API 일곱 개를 따로 부르지 않도록 `GET /api/teams/{teamId}/home` 하나로 묶고, 이를 새 Spring Modulith 모듈 `dev.teamai.home`(허용 의존: `common`, `team`, `session`, `board`, `rules`)에 둔다. `home`은 새로 계산하는 기록 없이 다른 모듈의 공개 API만 부르며, 저장하는 것은 '나에게 온 것'을 처리한 표시(`home_inbox_done`, V26)뿐이다. 다른 모듈은 `home`에 의존하지 않는다.
