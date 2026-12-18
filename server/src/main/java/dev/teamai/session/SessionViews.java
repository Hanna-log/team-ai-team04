package dev.teamai.session;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.teamai.ingest.EventView;

/** 세션 목록과 상세 응답. 원문 공유를 켠 이벤트의 {@code prompt}는 같은 팀의 팀원과 팀 키 모두 조회할 수 있다. */
public final class SessionViews {

	private SessionViews() {
	}

	public record Item(UUID id, String sessionId, UUID memberId, String memberName, String agent, Instant startedAt,
			Instant endedAt, boolean closed, Instant lastEventAt, int promptCount, int toolCount, int testsPassed,
			int testsFailed, String lastTestResult, String summary, Instant summaryAt, List<String> changedFiles, StructuredSummary structured,
			UUID cardId, long durationSeconds, ArchCheckResult archCheck, Commit commit) {

		public Item(UUID id, String sessionId, UUID memberId, String memberName, String agent, Instant startedAt,
				Instant endedAt, boolean closed, Instant lastEventAt, int promptCount, int toolCount, int testsPassed,
				int testsFailed, String lastTestResult, String summary, Instant summaryAt, List<String> changedFiles,
				StructuredSummary structured, UUID cardId, long durationSeconds, ArchCheckResult archCheck) {
			this(id, sessionId, memberId, memberName, agent, startedAt, endedAt, closed, lastEventAt, promptCount,
					toolCount, testsPassed, testsFailed, lastTestResult, summary, summaryAt, changedFiles, structured,
					cardId, durationSeconds, archCheck, null);
		}

		/** AI 세션이 아니라 팀원이 직접 한 커밋('직접 작업')이면 참. */
		public boolean human() {
			return commit != null;
		}

		public Item(UUID id, String sessionId, UUID memberId, String memberName, String agent, Instant startedAt,
				Instant endedAt, boolean closed, Instant lastEventAt, int promptCount, int toolCount, int testsPassed,
				int testsFailed, String lastTestResult, String summary, Instant summaryAt, List<String> changedFiles,
				StructuredSummary structured, UUID cardId, long durationSeconds) {
			this(id, sessionId, memberId, memberName, agent, startedAt, endedAt, closed, lastEventAt, promptCount,
					toolCount, testsPassed, testsFailed, lastTestResult, summary, summaryAt, changedFiles, structured,
					cardId, durationSeconds, null);
		}

	}

	/*
	 * Item: structured는 정해진 칸 요약(옛 자유 문장 요약만 있으면 null), durationSeconds는 시작부터 마지막 활동까지 걸린 시간,
	 * archCheck는 마지막 아키텍처 검사 결과(검사한 적 없으면 null).
	 */

	/** 직접 작업 커밋: 짧은 해시, 메시지 첫 줄(가림), 브랜치(없을 수 있음). */
	public record Commit(String hash, String message, String branch) {
	}

	public record FileChange(String path, int changeCount, Instant lastChangedAt) {
	}

	public record TestRun(String command, String result, Instant occurredAt) {
	}

	/**
	 * @param owner 요청한 키가 이 세션의 주인인지 여부.
	 */
	public record Detail(Item session, boolean owner, List<FileChange> files, List<TestRun> testRuns,
			List<EventView> events, int timeUnitMinutes) {

		public Detail(Item session, boolean owner, List<FileChange> files, List<TestRun> testRuns,
				List<EventView> events) {
			this(session, owner, files, testRuns, events, 0);
		}

	}

	/** 요약 한 벌(자유 문장과 정해진 칸). */
	public record SummarySnapshot(String summary, StructuredSummary structured) {
	}

	/** 요약을 고친 기록 한 줄. {@code before}는 처음 쓴 요약이면 {@code null}. */
	public record SummaryEdit(UUID id, Instant editedAt, UUID memberId, String memberName, SummarySnapshot before,
			SummarySnapshot after) {
	}

}
