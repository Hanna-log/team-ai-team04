package dev.teamai.session.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.DynamicUpdate;

import dev.teamai.ingest.AgentEventRecorded;

/** 팀원 한 명의 에이전트 세션 하나. 이벤트가 들어올 때마다 갱신된다. */
@Entity
@DynamicUpdate
@Table(name = "agent_session")
public class AgentSession {

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(name = "member_id", nullable = false)
	private UUID memberId;

	@Column(name = "session_id", nullable = false)
	private String sessionId;

	@Column(nullable = false)
	private String agent;

	@Column(name = "started_at", nullable = false)
	private Instant startedAt;

	@Column(name = "ended_at")
	private Instant endedAt;

	@Column(nullable = false)
	private boolean closed;

	@Column(name = "lifecycle_at", precision = 26, scale = 9)
	private BigDecimal lifecycleAt;

	@Column(name = "file_snapshot_at", precision = 26, scale = 9)
	private BigDecimal fileSnapshotAt;

	@Column(name = "file_snapshot_is_end")
	private Boolean fileSnapshotIsEnd;

	@Column(name = "file_snapshot_event_id")
	private UUID fileSnapshotEventId;

	@Column(name = "last_event_at", nullable = false)
	private Instant lastEventAt;

	@Column(name = "prompt_count", nullable = false)
	private int promptCount;

	@Column(name = "tool_count", nullable = false)
	private int toolCount;

	@Column(name = "tests_passed", nullable = false)
	private int testsPassed;

	@Column(name = "tests_failed", nullable = false)
	private int testsFailed;

	@Column
	private String summary;

	@Column(name = "summary_at")
	private Instant summaryAt;

	@Column(name = "summary_edited_at")
	private Instant summaryEditedAt;

	@Column(name = "summary_headline")
	private String summaryHeadline;

	@Column(name = "summary_status")
	private String summaryStatus;

	@Column(name = "summary_done")
	private String summaryDone;

	@Column(name = "summary_decisions")
	private String summaryDecisions;

	@Column(name = "summary_heads_up")
	private String summaryHeadsUp;

	@Column(name = "summary_remaining")
	private String summaryRemaining;

	@Column(name = "card_id")
	private UUID cardId;

	@Column(name = "arch_result")
	private String archResult;

	@Column(name = "arch_summary")
	private String archSummary;

	@Column(name = "arch_duration_ms")
	private Long archDurationMs;

	@Column(name = "arch_checked_at")
	private Instant archCheckedAt;

	@Column(name = "arch_kind")
	private String archKind;

	@Column(name = "commit_hash")
	private String commitHash;

	@Column(name = "commit_branch")
	private String commitBranch;

	/** 직접 작업 커밋 행의 {@code agent} 값. */
	public static final String HUMAN = "human";

	protected AgentSession() {
	}

	/** 직접 작업 커밋으로 채운다. 커밋 행은 처음부터 닫혀 있고 요약 칸에 메시지 첫 줄을 둔다. */
	public void recordCommit(String hash, String message, String branch, Instant at) {
		this.commitHash = hash;
		this.commitBranch = branch;
		this.closed = true;
		this.endedAt = at;
		this.summary = message;
		this.summaryAt = at;
	}

	public boolean isHuman() {
		return HUMAN.equals(agent);
	}

	public String getCommitHash() {
		return commitHash;
	}

	public String getCommitBranch() {
		return commitBranch;
	}

	/** 더 나중에 돌린 검사 결과만 남긴다(아웃박스로 늦게 온 옛 결과가 덮어쓰지 않게). */
	private void applyArchCheck(AgentEventRecorded.ArchCheck check, Instant at) {
		if (check == null || (archCheckedAt != null && at.isBefore(archCheckedAt))) {
			return;
		}
		archResult = check.result();
		archSummary = check.summary();
		archDurationMs = check.durationMs();
		archCheckedAt = at;
		archKind = check.kind();
	}

	public String getArchKind() {
		return archKind;
	}

	public String getArchResult() {
		return archResult;
	}

	public String getArchSummary() {
		return archSummary;
	}

	public Long getArchDurationMs() {
		return archDurationMs;
	}

	public Instant getArchCheckedAt() {
		return archCheckedAt;
	}

	public void apply(AgentEventRecorded e) {
		Instant at = e.occurredAt();
		if (at.isBefore(startedAt)) {
			startedAt = at;
		}
		if (at.isAfter(lastEventAt)) {
			lastEventAt = at;
		}
		switch (e.eventType()) {
			case AgentEventRecorded.SESSION_START -> applyLifecycle(at, false);
			case AgentEventRecorded.USER_PROMPT_SUBMIT -> promptCount++;
			case AgentEventRecorded.POST_TOOL_USE, AgentEventRecorded.POST_TOOL_USE_FAILURE -> toolCount++;
			case AgentEventRecorded.STOP -> endedAt = later(endedAt, at);
			case AgentEventRecorded.ARCH_CHECK -> applyArchCheck(e.archCheck(), at);
			case AgentEventRecorded.SESSION_END -> {
				endedAt = later(endedAt, at);
				applyLifecycle(at, true);
			}
			default -> {
			}
		}
		if ("passed".equals(e.testResult())) {
			testsPassed++;
		}
		else if ("failed".equals(e.testResult())) {
			testsFailed++;
		}
	}

	private void applyLifecycle(Instant at, boolean end) {
		BigDecimal order = occurrence(at);
		if (lifecycleAt == null || order.compareTo(lifecycleAt) > 0 || (order.compareTo(lifecycleAt) == 0 && end)) {
			lifecycleAt = order;
			closed = end;
		}
	}

	/** Stop/End의 파일 목록은 닫힘 상태와 독립적으로 갱신한다. */
	boolean acceptFileSnapshot(AgentEventRecorded event) {
		BigDecimal order = occurrence(event.occurredAt());
		boolean end = AgentEventRecorded.SESSION_END.equals(event.eventType());
		if (fileSnapshotAt != null) {
			int timeOrder = order.compareTo(fileSnapshotAt);
			if (timeOrder < 0 || (timeOrder == 0 && !winsSnapshotTie(event.eventPk(), end))) {
				return false;
			}
		}
		fileSnapshotAt = order;
		fileSnapshotIsEnd = end;
		fileSnapshotEventId = event.eventPk();
		return true;
	}

	private boolean winsSnapshotTie(UUID eventId, boolean end) {
		if (fileSnapshotEventId == null) {
			return false;
		}
		// 발생 시각이 같으면 SessionEnd, 같은 종류에서는 저장된 이벤트 UUID 순으로 결정한다.
		return end != fileSnapshotIsEnd ? end : eventId.compareTo(fileSnapshotEventId) > 0;
	}

	boolean editFollowsSnapshot(Instant at) {
		return fileSnapshotEventId == null || occurrence(at).compareTo(fileSnapshotAt) > 0;
	}

	/** 시간대나 DB의 타임스탬프 반올림에 관계없이 수신한 발생 시각을 정렬한다. */
	static BigDecimal occurrence(Instant at) {
		return BigDecimal.valueOf(at.getEpochSecond()).add(BigDecimal.valueOf(at.getNano(), 9));
	}

	/** 자유 문장 요약만 저장한다. 정해진 칸은 비운다. */
	public void updateSummary(String summary, Instant at) {
		updateSummary(summary, null, null, null, null, null, null, at);
	}

	/** 정해진 칸 요약. 목록 칸은 줄바꿈으로 이은 글이다. */
	public void updateSummary(String summary, String headline, String status, String done, String decisions,
			String headsUp, String remaining, Instant at) {
		this.summary = summary;
		this.summaryHeadline = headline;
		this.summaryStatus = status;
		this.summaryDone = done;
		this.summaryDecisions = decisions;
		this.summaryHeadsUp = headsUp;
		this.summaryRemaining = remaining;
		this.summaryAt = at;
	}

	public String getSummaryHeadline() {
		return summaryHeadline;
	}

	public String getSummaryStatus() {
		return summaryStatus;
	}

	public String getSummaryDone() {
		return summaryDone;
	}

	public String getSummaryDecisions() {
		return summaryDecisions;
	}

	public String getSummaryHeadsUp() {
		return summaryHeadsUp;
	}

	public String getSummaryRemaining() {
		return summaryRemaining;
	}

	public void linkCard(UUID cardId) {
		this.cardId = cardId;
	}

	public void markSummaryEdited(Instant at) {
		this.summaryEditedAt = at;
	}

	public Instant getSummaryEditedAt() {
		return summaryEditedAt;
	}

	private static Instant later(Instant a, Instant b) {
		return a == null || b.isAfter(a) ? b : a;
	}

	public UUID getId() {
		return id;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public UUID getMemberId() {
		return memberId;
	}

	public String getSessionId() {
		return sessionId;
	}

	public String getAgent() {
		return agent;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getEndedAt() {
		return endedAt;
	}

	public boolean isClosed() {
		return closed;
	}

	public Instant getLastEventAt() {
		return lastEventAt;
	}

	public int getPromptCount() {
		return promptCount;
	}

	public int getToolCount() {
		return toolCount;
	}

	public int getTestsPassed() {
		return testsPassed;
	}

	public int getTestsFailed() {
		return testsFailed;
	}

	public String getSummary() {
		return summary;
	}

	public Instant getSummaryAt() {
		return summaryAt;
	}

	public UUID getCardId() {
		return cardId;
	}

}
