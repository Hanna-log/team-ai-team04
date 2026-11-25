/**
 * 공용 규칙 파일(.teamai/standards.md, AGENTS.md 등) 변경 이력. 훅이 보낸 내용을 파일별 버전으로 남기고, 팀에서 처음 받은 버전 뒤의
 * 변경을 승인 대기로 보여 준다.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Rules",
		allowedDependencies = { "common", "team", "ingest" })
package dev.teamai.rules;
