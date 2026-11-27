# 02: 웹 로그인을 httpOnly 쿠키로 + 백업을 오라클 Object Storage로

**무엇을 만드나:** 웹 화면은 키를 브라우저 저장소(localStorage)에 두지 않는다. 키를 넣으면 서버가 키를 확인하고 **키가 아닌** 무작위 세션 토큰을 `__Host-` httpOnly 쿠키로 내려 주고, 새로고침하면 그 쿠키로 다시 들어온다. 쿠키로 들어온 상태 변경 요청은 `Origin`을 확인해 다른 사이트에서 온 요청(CSRF)을 403으로 막는다. 훅·IntelliJ 확장·설정 명령은 지금처럼 `Authorization: Bearer <키>`를 쓴다. 매일 만드는 암호화 DB 백업은 서버에 쓰기 전용 주소 파일이 있으면 오라클 Object Storage로도 올린다.

**막힘 관계:** `security/01` 배포 전 보안 다지기(끝남), `deploy/01` 오라클 Compose + Caddy(끝남). 버킷과 쓰기 전용 주소(PAR)는 morca가 만든다.

**상태:** `done`

**결정:** [ADR 0013](../../adr/0013-web-session-cookie.md)

## 완료 기준
- [x] `POST /api/session`: 기록 키·팀 키를 본문으로 받아 확인, 쿠키 `__Host-teamai_session`(Secure, HttpOnly, SameSite=Strict, Path=/), 쿠키 값은 키가 아님 (서버 통합 테스트)
- [x] 세션 토큰은 DB에 SHA-256 해시만 저장(Flyway `V20__web_session.sql`), 만료 14일·7일 안 쓰면 끝 (서버 통합 테스트)
- [x] `DELETE /api/session`이 세션과 쿠키를 지움, 뒤에 401 (서버 통합 테스트)
- [x] 기록 키 재발급 → 그 팀원의 기록 키 세션 끝, 팀 키 재발급 → 그 팀의 팀 키 세션 끝 (서버 통합 테스트)
- [x] 모든 웹 API가 Bearer 또는 세션 쿠키로 들어오고 권한은 같음, Bearer는 그대로 (서버 통합 테스트)
- [x] 쿠키 요청의 POST·PUT·PATCH·DELETE는 `Origin`이 우리 주소가 아니면(또는 없으면) 403 (서버 통합 테스트)
- [x] 로그인 시도에도 틀린 키 막기(같은 IP 10번/1분 → 10분) (서버 통합 테스트)
- [x] 웹: 키를 어디에도 저장하지 않음, 옛 localStorage 키는 한 번 세션으로 바꾸고 지움, '키 변경(로그아웃)'은 `DELETE /api/session` (웹 화면 테스트)
- [x] Vite 개발 프록시에서도 로그인 됨(같은 주소에서 온 `Origin`만 서버 주소로 바꿔 넘김)
- [x] `/v1/sessions/{id}/overlaps`가 다른 팀 세션이면 404 (팀 경계 교차 점검)
- [x] `deploy/backup.sh`: `~/.config/teamai/backup-par-url`(권한 600)이 있으면 날짜 이름으로 `PUT`, 주소 출력 안 함, 실패하면 디스코드 알림·로컬 사본 유지, 없으면 건너뛴다고 한 줄 (스크립트 테스트)
- [x] README: 백업 올리기 설정, 웹 세션·CSRF 막기 안내
