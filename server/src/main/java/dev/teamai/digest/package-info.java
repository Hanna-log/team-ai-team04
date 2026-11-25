/**
 * 매일 진행 요약: 지난 24시간의 세션 요약·카드 이동·겹침을 모아 팀 디스코드 웹훅으로 보낸다. 서버에서 AI를 부르지 않는다(ADR 0004).
 */
@org.springframework.modulith.ApplicationModule(displayName = "Digest",
		allowedDependencies = { "common", "team", "session", "board", "rules" })
package dev.teamai.digest;
