package dev.teamai.ingest;

import java.time.Instant;
import java.util.UUID;

/**
 * 저장된 이벤트 조회 결과. {@code prompt}는 팀원이 원문 공유({@code sharePrompts})를 켜고 보낸 경우에만 채워지며,
 * 같은 팀의 팀원과 팀 키로 조회할 수 있다.
 */
public record EventView(UUID id, UUID memberId, String sessionId, String event, String agent, Instant occurredAt,
		Instant receivedAt, String toolName, String filePath, String testCommand, String testResult, String detail,
		String prompt) {

	public boolean hasPrompt() {
		return prompt != null;
	}

}
