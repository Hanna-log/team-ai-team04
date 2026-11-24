package dev.teamai.session;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.teamai.ingest.EventView;

/** 세션 목록과 상세 응답. 프롬프트 원문은 {@link Detail#events()} 안에서 본인에게만 채워진다. */
public final class SessionViews {

	private SessionViews() {
	}

	public record Item(UUID id, String sessionId, UUID memberId, String memberName, String agent, Instant startedAt,
			Instant endedAt, boolean closed, Instant lastEventAt, int promptCount, int toolCount, int testsPassed,
			int testsFailed, String lastTestResult, String summary, Instant summaryAt, List<String> changedFiles) {
	}

	public record FileChange(String path, int changeCount, Instant lastChangedAt) {
	}

	public record TestRun(String command, String result, Instant occurredAt) {
	}

	/**
	 * @param owner 요청한 키가 이 세션의 주인인지. true일 때만 events 안의 prompt가 채워진다.
	 */
	public record Detail(Item session, boolean owner, List<FileChange> files, List<TestRun> testRuns,
			List<EventView> events) {
	}

}
