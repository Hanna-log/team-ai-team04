package dev.teamai.ingest;

import java.time.Instant;
import java.util.UUID;

/**
 * 저장된 이벤트 조회 결과. {@code prompt}는 본인 키로 조회할 때만 채운다(호출하는 쪽이 책임진다).
 */
public record EventView(UUID id, UUID memberId, String sessionId, String event, String agent, Instant occurredAt,
		Instant receivedAt, String toolName, String filePath, String testCommand, String testResult, String detail,
		String prompt) {

	public EventView withoutPrompt() {
		return prompt == null ? this
				: new EventView(id, memberId, sessionId, event, agent, occurredAt, receivedAt, toolName, filePath,
						testCommand, testResult, detail, null);
	}

	public boolean hasPrompt() {
		return prompt != null;
	}

}
