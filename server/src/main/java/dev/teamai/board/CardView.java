package dev.teamai.board;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 계획판 카드 응답.
 * @param description 카드 설명. 없으면 {@code null}.
 * @param assignee 담당자. 없으면 {@code null}.
 * @param fileScope 건드릴 파일 범위(경로 패턴 목록).
 * @param sessions 이 카드로 시작해 연결된 세션 목록(최근 활동순).
 */
public record CardView(UUID id, UUID teamId, String title, String description, CardStatus status, Assignee assignee,
		LocalDate dueDate, List<String> fileScope, List<AgentSession> sessions, Instant createdAt, Instant updatedAt) {

	/**
	 * @param agent 팀원 기록에 있는 에이전트(예: claude-code).
	 * @param session 이 카드에 연결된 대표 AI 세션(진행 중 세션 우선, 없으면 최근 연결 세션, 연결이 없으면 {@code null}).
	 */
	public record Assignee(UUID memberId, String name, String agent, AgentSession session) {
	}

	/** @param active 아직 끝나지 않은 세션이면 true. */
	public record AgentSession(UUID id, String sessionId, String memberName, String agent, boolean active,
			String summary, Instant lastEventAt) {
	}

}
