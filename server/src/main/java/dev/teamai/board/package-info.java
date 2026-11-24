/**
 * 계획판: 작업 카드 만들기와 상태 옮기기. 담당자 정보는 team, AI 세션 연결 상태는 session에서 읽는다.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Board",
		allowedDependencies = { "common", "team", "session" })
package dev.teamai.board;
