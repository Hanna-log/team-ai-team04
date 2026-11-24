/**
 * 세션 묶기, 세션·요약 조회. ingest의 이벤트를 받아 세션을 갱신한다.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Session",
		allowedDependencies = { "common", "team", "ingest" })
package dev.teamai.session;
