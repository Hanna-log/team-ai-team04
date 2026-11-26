/** 실시간 디스코드 알림: 겹침(원래 작업하던 팀원을 @로), 공용 규칙 승인 요청, 세션 끝 검사 실패. 매일 요약의 웹훅 주소를 쓴다. */
@org.springframework.modulith.ApplicationModule(displayName = "Alerts",
		allowedDependencies = { "common", "team", "ingest", "session", "board", "rules", "digest" })
package dev.teamai.alerts;
