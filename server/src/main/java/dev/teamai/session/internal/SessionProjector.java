package dev.teamai.session.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.ingest.AgentEventRecorded;
import dev.teamai.session.HumanCommitRecorded;
import dev.teamai.session.SessionBranchLinkRequested;
import dev.teamai.session.SessionCardLinkRequested;
import dev.teamai.session.SessionFilesSettled;
import dev.teamai.session.SessionOverlapContinued;

import static dev.teamai.session.internal.AgentSession.occurrence;

/**
 * ingest 모듈이 발행한 이벤트를 받아 세션으로 묶는다. 이벤트 저장과 같은 트랜잭션에서 동기로 처리해서, 응답이 나간 시점에는
 * 세션 조회에도 바로 반영돼 있다.
 */
@Component
class SessionProjector {

	private final AgentSessionRepository sessions;

	private final SessionTestRunRepository testRuns;

	private final ApplicationEventPublisher publisher;

	private final HumanWorkRepository humanWork;

	/** IntelliJ 확장이 '편집 중' 직접 작업을 보낼 때 쓰는 세션 ID. */
	static final String IDE_EDITING_SESSION = "ide-editing";

	private final HumanEditingRepository humanEditing;

	SessionProjector(AgentSessionRepository sessions, SessionTestRunRepository testRuns,
			ApplicationEventPublisher publisher, HumanWorkRepository humanWork, HumanEditingRepository humanEditing) {
		this.humanWork = humanWork;
		this.humanEditing = humanEditing;
		this.sessions = sessions;
		this.testRuns = testRuns;
		this.publisher = publisher;
	}

	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(AgentEventRecorded e) {
		if (e.isHumanWork()) {
			if (e.isNonEditingGitSync()) {
				return;
			}
			List<String> files = e.changedFiles() == null ? List.of() : e.changedFiles();
			if (IDE_EDITING_SESSION.equals(e.sessionId())) {
				// IDE 편집 중 보고: 겹침·지금 작업 중에만 쓰고 커밋(팀 기록 줄)은 만들지 않는다.
				humanEditing.upsert(e.memberId(), e.teamId(),
						String.join("\n", files.stream().distinct().sorted().toList()), e.occurredAt());
				return;
			}
			humanWork.upsert(e.memberId(), e.teamId(), String.join("\n", files.stream().distinct().sorted().toList()),
					e.occurredAt());
			if (e.commit() != null) {
				recordCommit(e);
			}
			return;
		}
		sessions.insertIfAbsent(UUID.randomUUID(), e.teamId(), e.memberId(), e.sessionId(), e.agent(),
				e.occurredAt());
		AgentSession session = sessions.lockByMemberAndSessionId(e.memberId(), e.sessionId())
			.orElseThrow(() -> new IllegalStateException("세션을 만들지 못했습니다: " + e.sessionId()));
		session.apply(e);
		if (e.cardId() != null) {
			publisher.publishEvent(new SessionCardLinkRequested(session.getId(), e.teamId(), e.cardId()));
		}
		else if (e.branch() != null && !e.branch().isBlank() && session.getCardId() == null) {
			publisher.publishEvent(new SessionBranchLinkRequested(session.getId(), e.teamId(), e.branch()));
		}
		if (e.changesFile()) {
			if (session.editFollowsSnapshot(e.occurredAt())) {
				sessions.upsertFile(UUID.randomUUID(), session.getId(), e.filePath(), e.occurredAt(),
						occurrence(e.occurredAt()));
			}
			else {
				sessions.countEditOfRetainedFile(session.getId(), e.filePath());
			}
		}
		if (e.changedFiles() != null && session.acceptFileSnapshot(e)) {
			if (e.changedFiles().isEmpty()) {
				sessions.deleteFilesThrough(session.getId(), occurrence(e.occurredAt()));
			}
			else {
				sessions.deleteFilesNotInThrough(session.getId(), e.changedFiles(), occurrence(e.occurredAt()));
				for (String path : e.changedFiles()) {
					sessions.upsertGitFile(UUID.randomUUID(), session.getId(), path, e.occurredAt(),
							occurrence(e.occurredAt()));
				}
			}
			publisher.publishEvent(new SessionFilesSettled(session.getId(), e.teamId(), e.memberId(), e.sessionId(),
					session.getCardId(), List.copyOf(e.changedFiles())));
		}
		if (e.changesFile() && e.overlapContinuedCardIds() != null && !e.overlapContinuedCardIds().isEmpty()) {
			publisher.publishEvent(new SessionOverlapContinued(session.getId(), e.teamId(), e.memberId(),
					session.getCardId(), e.filePath(), List.copyOf(e.overlapContinuedCardIds()), e.occurredAt()));
		}
		if (e.testResult() != null) {
			String command = e.testCommand() != null ? e.testCommand() : "(테스트 명령)";
			testRuns.save(new SessionTestRun(session.getId(), command, e.testResult(), e.occurredAt()));
		}
	}

	/** 커밋 직전까지 움직인 AI 세션이 같은 파일을 고쳤으면 그 AI 세션의 커밋으로 본다. */
	static final java.time.Duration AI_COMMIT_WINDOW = java.time.Duration.ofMinutes(30);

	/**
	 * 직접 작업 커밋 하나를 닫힌 기록 행으로 남긴다. 같은 커밋(재전송)은 한 번만, AI 세션 중 커밋은 AI 세션의 일이라 남기지 않는다.
	 */
	private void recordCommit(AgentEventRecorded e) {
		AgentEventRecorded.Commit c = e.commit();
		List<String> files = c.files() == null ? List.of() : c.files();
		if (madeInAiSession(e, files)) {
			return;
		}
		String sessionId = "git-commit-" + c.hash();
		if (sessions.insertIfAbsent(UUID.randomUUID(), e.teamId(), e.memberId(), sessionId, AgentSession.HUMAN,
				e.occurredAt()) == 0) {
			return;
		}
		AgentSession row = sessions.lockByMemberAndSessionId(e.memberId(), sessionId)
			.orElseThrow(() -> new IllegalStateException("직접 작업 기록을 만들지 못했습니다: " + sessionId));
		row.recordCommit(c.hash(), c.message(), c.branch(), e.occurredAt());
		for (String path : files) {
			sessions.upsertGitFile(UUID.randomUUID(), row.getId(), path, e.occurredAt(), occurrence(e.occurredAt()));
		}
		publisher.publishEvent(new HumanCommitRecorded(row.getId(), e.teamId(), e.memberId(), c.branch(),
				List.copyOf(files)));
	}

	private boolean madeInAiSession(AgentEventRecorded e, List<String> files) {
		if (files.isEmpty()) {
			return false;
		}
		List<AgentSession> open = sessions.findByMemberIdAndClosedFalseAndAgentNotAndLastEventAtAfter(e.memberId(),
				AgentSession.HUMAN, e.occurredAt().minus(AI_COMMIT_WINDOW));
		if (open.isEmpty()) {
			return false;
		}
		java.util.Set<String> commitFiles = java.util.Set.copyOf(files);
		return sessions.findFiles(open.stream().map(AgentSession::getId).toList())
			.stream()
			.anyMatch(f -> commitFiles.contains(f.getPath()));
	}

}
