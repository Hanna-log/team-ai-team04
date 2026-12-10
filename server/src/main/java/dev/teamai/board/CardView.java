package dev.teamai.board;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import dev.teamai.session.ArchCheckResult;
import dev.teamai.session.SessionViews;
import dev.teamai.session.StructuredSummary;

/**
 * 계획판 카드 응답.
 * @param number 팀마다 1부터 늘어나는 짧은 카드 번호(브랜치 이름 {@code card-12-login}에 쓴다).
 * @param description 카드 설명. 없으면 {@code null}.
 * @param assignee 담당자. 없으면 {@code null}.
 * @param fileScope 건드릴 파일 범위(경로 패턴 목록).
 * @param sessions 이 카드로 시작해 연결된 세션 목록(최근 활동순).
 * @param overlaps 이 카드와 다른 팀원 작업의 겹침 기록(최근순).
 * @param activities 카드 활동 기록(최근순). 겹침 경고 뒤 계속하기와 담당자 변경이 남는다.
 * @param handoff 이전 담당자에게서 이어받을 내용. 지금 담당자가 아닌 팀원의 연결 세션이 없으면 {@code null}.
 * @param archCheck 연결된 세션들 중 가장 나중에 돌린 아키텍처 검사 결과(카드 배지). 검사한 적 없으면 {@code null}.
 * @param recentComments 개인 키로 카드 하나를 읽을 때만: 그 팀원의 이 카드 마지막(끝난) AI 세션 이후 댓글, 그런 세션이 없으면 최근
 * 댓글(각각 최대 10개, 오래된 것 먼저). 그 밖에는 {@code null}.
 * @param createdBy 카드를 만든 팀원(개인 키로 만들었을 때). 그 팀원만 개인 키로 지울 수 있다. 없으면 {@code null}(팀 키로만 지움).
 */
public record CardView(UUID id, UUID teamId, int number, String title, String description, CardStatus status, Assignee assignee,
		LocalDate dueDate, List<String> fileScope, List<AgentSession> sessions, List<Overlap> overlaps, List<Activity> activities,
		Handoff handoff, Instant createdAt,
		Instant updatedAt, ArchCheckResult archCheck, List<CardThread.ContextComment> recentComments,
		List<CardThread.ReviewTodo> reviewTodos, GitHubIssue githubIssue, UUID createdBy) {

	public CardView(UUID id, UUID teamId, int number, String title, String description, CardStatus status,
			Assignee assignee, LocalDate dueDate, List<String> fileScope, List<AgentSession> sessions,
			List<Overlap> overlaps, List<Activity> activities, Handoff handoff, Instant createdAt, Instant updatedAt,
			ArchCheckResult archCheck) {
		this(id, teamId, number, title, description, status, assignee, dueDate, fileScope, sessions, overlaps,
				activities, handoff, createdAt, updatedAt, archCheck, null, null, null, null);
	}

	/**
	 * 다른 항목만 바꾼 사본: 개인 키로 한 카드를 읽을 때 다음 AI 세션에 넣을 댓글과 PR 리뷰 '고칠 것'({@code reviewTodos}: 그 팀원의 이
	 * 카드 마지막 끝난 세션 이후 수정 요청·줄 단위 의견)을 붙인다.
	 */
	public CardView withContext(List<CardThread.ContextComment> comments, List<CardThread.ReviewTodo> todos) {
		return new CardView(id, teamId, number, title, description, status, assignee, dueDate, fileScope, sessions,
				overlaps, activities, handoff, createdAt, updatedAt, archCheck, comments, todos, githubIssue, createdBy);
	}

	public CardView(UUID id, UUID teamId, int number, String title, String description, CardStatus status,
			Assignee assignee, LocalDate dueDate, List<String> fileScope, List<AgentSession> sessions,
			List<Overlap> overlaps, List<Activity> activities, Handoff handoff, Instant createdAt, Instant updatedAt) {
		this(id, teamId, number, title, description, status, assignee, dueDate, fileScope, sessions, overlaps,
				activities, handoff, createdAt, updatedAt, null);
	}

	/**
	 * @param agent 팀원 기록에 있는 에이전트(예: claude-code).
	 * @param session 이 카드에 연결된 대표 AI 세션(진행 중 세션 우선, 없으면 최근 연결 세션, 연결이 없으면 {@code null}).
	 */
	public record Assignee(UUID memberId, String name, String agent, AgentSession session) {
	}

	/** @param active 아직 끝나지 않은 세션이면 true. */
	public record AgentSession(UUID id, String sessionId, String memberName, String agent, boolean active,
			String summary, Instant lastEventAt, StructuredSummary structured, int changedFileCount, int testsPassed,
			int testsFailed, long durationSeconds, ArchCheckResult archCheck, SessionViews.Commit commit, UUID memberId) {

		public AgentSession(UUID id, String sessionId, String memberName, String agent, boolean active, String summary,
				Instant lastEventAt, StructuredSummary structured, int changedFileCount, int testsPassed,
				int testsFailed, long durationSeconds, ArchCheckResult archCheck, SessionViews.Commit commit) {
			this(id, sessionId, memberName, agent, active, summary, lastEventAt, structured, changedFileCount,
					testsPassed, testsFailed, durationSeconds, archCheck, commit, null);
		}

		/** {@code commit}이 있으면 AI 세션이 아니라 직접 작업 커밋이다. */
		public AgentSession(UUID id, String sessionId, String memberName, String agent, boolean active, String summary,
				Instant lastEventAt, StructuredSummary structured, int changedFileCount, int testsPassed,
				int testsFailed, long durationSeconds, ArchCheckResult archCheck) {
			this(id, sessionId, memberName, agent, active, summary, lastEventAt, structured, changedFileCount,
					testsPassed, testsFailed, durationSeconds, archCheck, null);
		}

		public AgentSession(UUID id, String sessionId, String memberName, String agent, boolean active, String summary,
				Instant lastEventAt, StructuredSummary structured, int changedFileCount, int testsPassed,
				int testsFailed, long durationSeconds) {
			this(id, sessionId, memberName, agent, active, summary, lastEventAt, structured, changedFileCount,
					testsPassed, testsFailed, durationSeconds, null);
		}

	}

	/**
	 * 겹침 기록 하나.
	 * @param withCardId 상대 카드. 상대 세션이 카드와 연결되지 않았으면 {@code null}.
	 * @param files 겹친 파일(저장소 상대 경로).
	 * @param humanWork 상대가 AI 세션이 아니라 직접 작업(로컬 git 훅 기록)이면 true. 이때 상대 카드는 {@code null}.
	 */
	public record Overlap(Instant detectedAt, UUID withMemberId, String withMemberName, UUID withCardId,
			String withCardTitle, List<String> files, boolean humanWork) {

		public Overlap(Instant detectedAt, UUID withMemberId, String withMemberName, UUID withCardId,
				String withCardTitle, List<String> files) {
			this(detectedAt, withMemberId, withMemberName, withCardId, withCardTitle, files, false);
		}

	}

	/**
	 * 카드 활동 기록 하나.
	 * @param kind {@code OVERLAP_CONTINUED}(겹침 경고를 보고 계속 고침) 또는 {@code ASSIGNEE_CHANGED}(담당자 변경).
	 * @param memberName 계속하기를 고르거나 담당자를 바꾼 팀원. 팀 키로 바꿨으면 {@code null}.
	 * @param fromMemberName 담당자 변경의 이전 담당자(없었으면 {@code null}).
	 * @param toMemberName 담당자 변경의 새 담당자(비웠으면 {@code null}).
	 * @param withCardId 겹친 상대 카드. 상대가 카드 없는 세션이면 {@code null}.
	 * @param withMemberName 겹친 상대 팀원.
	 * @param filePath 고친 파일(저장소 상대 경로).
	 */
	public record Activity(Instant occurredAt, String kind, UUID memberId, String memberName, UUID withCardId,
			String withCardTitle, String withMemberName, String filePath, String fromMemberName,
			String toMemberName) {
	}

	/**
	 * 카드 이어받기 인수인계. 서버는 AI를 부르지 않고 이미 저장된 요약·바뀐 파일·겹침·활동 기록만 모은다(ADR 0004).
	 * @param remaining 남은 일. 카드 설명을 그대로 쓴다(없으면 {@code null}).
	 * @param sessions 지금 담당자가 아닌 팀원의 연결 세션(최근순, 최대 {@code BoardService.HANDOFF_SESSIONS}개).
	 * @param changedFiles 그 세션들의 바뀐 파일 묶음(최대 {@code BoardService.HANDOFF_FILES}개).
	 * @param truncatedFiles 길이 제한으로 빠진 파일 수.
	 */
	public record Handoff(String remaining, List<HandoffSession> sessions, List<String> changedFiles,
			int truncatedFiles, List<Overlap> overlaps, List<Activity> activities) {
	}

	/** @param structured 정해진 칸 요약. 옛 자유 문장 요약만 있으면 {@code null}. 인수인계에서는 남은 일·결정과 이유를 먼저 쓴다. */
	public record HandoffSession(String sessionId, String memberName, String summary, Instant lastEventAt,
			List<String> changedFiles, StructuredSummary structured, SessionViews.Commit commit) {

		public HandoffSession(String sessionId, String memberName, String summary, Instant lastEventAt,
				List<String> changedFiles, StructuredSummary structured) {
			this(sessionId, memberName, summary, lastEventAt, changedFiles, structured, null);
		}
	}

	/**
	 * 작업 전 겹침 검사용 목록 한 줄: 다른 팀원의 진행 중 카드 범위와 그 카드에 연결된 세션의 바뀐 파일.
	 * {@code humanWork}가 true인 줄은 카드가 아니라 그 팀원이 직접 고친 파일(최근 로컬 git 훅 기록)이며 {@code cardId}·{@code title}이 없다.
	 */
	public record WatchCard(UUID cardId, String title, UUID memberId, String memberName, List<String> fileScope,
			List<String> changedFiles, boolean humanWork) {

		public WatchCard(UUID cardId, String title, UUID memberId, String memberName, List<String> fileScope,
				List<String> changedFiles) {
			this(cardId, title, memberId, memberName, fileScope, changedFiles, false);
		}

	}

}
