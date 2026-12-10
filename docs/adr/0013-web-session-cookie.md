# 웹 화면은 키 대신 httpOnly 세션 쿠키로 들어온다

[ADR 0006](0006-bearer-keys-without-login.md)의 키 두 종류(팀 키·개인 키)는 그대로 두되, 웹 화면은 키를 localStorage에 두지 않는다. 화면에 악성 스크립트가 들어오면 localStorage의 키는 그대로 읽혀 나가고, 키는 만료가 없어 피해가 오래 간다. 그래서 `POST /api/session`이 키를 한 번 확인한 뒤 키가 아닌 무작위 세션 토큰(`tai_s_…`)을 `__Host-teamai_session` 쿠키(`Secure; HttpOnly; SameSite=Strict; Path=/`)로 내려 준다. 스크립트는 쿠키를 읽을 수 없고, 토큰은 DB(`web_session`)에 SHA-256 해시로만 남으며 14일(절대)·7일(안 씀) 뒤 끝난다. 세션은 만든 키를 기억해서(개인 키 id, 팀 키 해시) 키를 다시 발급하면 그 키로 만든 세션이 함께 끝난다.

서버 안에서는 쿠키를 `Authorization: Bearer tai_s_…`로 바꿔 넘기는 필터 하나만 두어, 기존 컨트롤러·권한 검사·요청 수 제한·틀린 키 막기를 그대로 쓴다. 훅·IntelliJ 확장·설정 명령은 브라우저가 아니라 지금처럼 Bearer 키를 쓴다.

**CSRF:** 쿠키는 브라우저가 자동으로 붙이므로, 쿠키로 들어온 POST·PUT·PATCH·DELETE는 `Origin`이 요청 `Host`와 같거나 허용 출처(`teamai.cors.allowed-origins`)일 때만 받고 아니면 403이다. `SameSite=Strict`와 겹으로 막는다. Bearer 요청은 브라우저가 자동으로 붙이지 않으므로 검사하지 않는다.

## Considered Options

- **localStorage 유지 + CSP만 강화**: 스크립트 주입이 한 번이라도 뚫리면 만료 없는 키가 새어 나간다.
- **쿠키에 키 원문을 그대로**: 쿠키가 새면 만료 없는 키가 새고, 로그아웃해도 키가 살아 있다.
- **CSRF 토큰(이중 제출)**: 같은 주소에서만 쓰는 단일 화면이라 `SameSite=Strict` + `Origin` 확인으로 충분하고, 토큰 배포 코드가 늘어난다.
