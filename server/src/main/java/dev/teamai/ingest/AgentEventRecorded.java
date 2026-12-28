package dev.teamai.ingest;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 이벤트 하나가 저장된 뒤 발행되는 도메인 이벤트. session 모듈이 이를 받아 세션으로 묶는다.
 * 원문은 담지 않는다. {@code overlapContinuedCardIds}는 작업 전 겹침 경고 뒤 계속하기를 고른 상대 카드다(없으면 빈 목록).
 */
public record AgentEventRecorded(UUID eventPk, UUID teamId, UUID memberId, String sessionId, String eventType,
		String agent, Instant occurredAt, String toolName, String filePath, String testCommand, String testResult,
		List<String> changedFiles, UUID cardId, List<UUID> overlapContinuedCardIds, ArchCheck archCheck,
		Commit commit, String branch) {

	/** {@code branch}는 카드 ID 없이 열린 AI 세션의 지금 브랜치(SessionStart·Stop에서만, 이미 가려져 있음). */
	public AgentEventRecorded(UUID eventPk, UUID teamId, UUID memberId, String sessionId, String eventType,
			String agent, Instant occurredAt, String toolName, String filePath, String testCommand,
			String testResult, List<String> changedFiles, UUID cardId, List<UUID> overlapContinuedCardIds,
			ArchCheck archCheck, Commit commit) {
		this(eventPk, teamId, memberId, sessionId, eventType, agent, occurredAt, toolName, filePath, testCommand,
				testResult, changedFiles, cardId, overlapContinuedCardIds, archCheck, commit, null);
	}

	/** 직접 작업 커밋({@link #HUMAN_WORK}의 커밋에서만 있음). 메시지·브랜치는 이미 가려져 있다. */
	public record Commit(String hash, String message, String branch, List<String> files) {
	}

	public AgentEventRecorded(UUID eventPk, UUID teamId, UUID memberId, String sessionId, String eventType,
			String agent, Instant occurredAt, String toolName, String filePath, String testCommand,
			String testResult, List<String> changedFiles, UUID cardId, List<UUID> overlapContinuedCardIds,
			ArchCheck archCheck) {
		this(eventPk, teamId, memberId, sessionId, eventType, agent, occurredAt, toolName, filePath, testCommand,
				testResult, changedFiles, cardId, overlapContinuedCardIds, archCheck, null);
	}

	/** 아키텍처 검사 결과({@link #ARCH_CHECK} 이벤트에서만 있음). 요약은 이미 가려져 있다. */
	public record ArchCheck(String result, String summary, long durationMs, String kind) {

		public ArchCheck(String result, String summary, long durationMs) {
			this(result, summary, durationMs, null);
		}
	}

	public AgentEventRecorded(UUID eventPk, UUID teamId, UUID memberId, String sessionId, String eventType,
			String agent, Instant occurredAt, String toolName, String filePath, String testCommand,
			String testResult, List<String> changedFiles, UUID cardId, List<UUID> overlapContinuedCardIds) {
		this(eventPk, teamId, memberId, sessionId, eventType, agent, occurredAt, toolName, filePath, testCommand,
				testResult, changedFiles, cardId, overlapContinuedCardIds, null);
	}

	public AgentEventRecorded(UUID eventPk, UUID teamId, UUID memberId, String sessionId, String eventType,
			String agent, Instant occurredAt, String toolName, String filePath, String testCommand,
			String testResult, List<String> changedFiles, UUID cardId) {
		this(eventPk, teamId, memberId, sessionId, eventType, agent, occurredAt, toolName, filePath, testCommand,
				testResult, changedFiles, cardId, List.of());
	}

	public static final String SESSION_START = "SessionStart";

	public static final String USER_PROMPT_SUBMIT = "UserPromptSubmit";

	public static final String POST_TOOL_USE = "PostToolUse";

	public static final String POST_TOOL_USE_FAILURE = "PostToolUseFailure";

	public static final String STOP = "Stop";

	public static final String SESSION_END = "SessionEnd";

	/** 로컬 git 훅이 보낸 사람 작업(직접 고친 파일) 스냅숏. 세션을 만들지 않는다. */
	public static final String HUMAN_WORK = "HumanWork";

	/** 로컬 git 훅({@code git-hook.sh})이 쓰는 고정 세션 ID. */
	public static final String GIT_HUMAN_WORK_SESSION = "git-human-work";

	private static final Pattern MERGE_COMMIT_PATTERN = Pattern.compile(
			"^(?:merge\\b(?:\\s*\\([^)]*\\))?\\s*[:;]|merge\\s+(?:branch|pull\\s+request|remote-tracking\\s+branch|tag|commit|\\S+\\s+into)\\b)",
			Pattern.CASE_INSENSITIVE);

	/** Stop 훅이 돌린 아키텍처 검사 결과. */
	public static final String ARCH_CHECK = "ArchCheck";

	public static final Set<String> TYPES = Set.of(SESSION_START, USER_PROMPT_SUBMIT, POST_TOOL_USE,
			POST_TOOL_USE_FAILURE, STOP, SESSION_END, HUMAN_WORK, ARCH_CHECK);

	public boolean isHumanWork() {
		return HUMAN_WORK.equals(eventType);
	}

	/**
	 * 로컬 git 훅의 {@code post-merge}·{@code post-checkout} 스냅숏({@code commit == null})이거나 머지 커밋인지.
	 * 이런 이벤트는 {@code develop}에서 당겨온 다른 팀원의 파일이 섞이므로 직접 작업 파일 저장과 겹침 알림에서 제외한다.
	 */
	public boolean isNonEditingGitSync() {
		if (!isHumanWork()) {
			return false;
		}
		if (commit != null) {
			return isMergeCommit(commit);
		}
		return GIT_HUMAN_WORK_SESSION.equals(sessionId);
	}

	public static boolean isMergeCommit(Commit commit) {
		if (commit == null || commit.message() == null) {
			return false;
		}
		return MERGE_COMMIT_PATTERN.matcher(commit.message().strip()).find();
	}

	/** 파일을 바꾸는 도구. 이 도구의 file_path만 "바뀐 파일"로 센다(Read 등은 제외). */
	public static final Set<String> FILE_CHANGING_TOOLS = Set.of("Write", "Edit", "MultiEdit", "NotebookEdit");

	public boolean changesFile() {
		return POST_TOOL_USE.equals(eventType) && filePath != null && toolName != null
				&& FILE_CHANGING_TOOLS.contains(toolName);
	}

}
