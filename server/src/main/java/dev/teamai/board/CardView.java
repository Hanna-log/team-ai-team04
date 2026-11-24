package dev.teamai.board;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 계획판 카드 응답.
 * @param assignee 담당자. 없으면 {@code null}.
 * @param fileScope 건드릴 파일 범위(경로 패턴 목록).
 */
public record CardView(UUID id, UUID teamId, String title, CardStatus status, Assignee assignee, LocalDate dueDate,
		List<String> fileScope, Instant createdAt, Instant updatedAt) {

	/**
	 * @param agent 팀원 기록에 있는 에이전트(예: claude-code).
	 * @param session 담당자의 가장 최근 AI 세션. 기록이 없으면 {@code null}.
	 */
	public record Assignee(UUID memberId, String name, String agent, AgentSession session) {
	}

	/** @param active 아직 끝나지 않은 세션이면 true. */
	public record AgentSession(UUID id, String sessionId, boolean active, Instant lastEventAt) {
	}

}
