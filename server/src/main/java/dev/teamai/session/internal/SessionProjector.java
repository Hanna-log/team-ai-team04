package dev.teamai.session.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.ingest.AgentEventRecorded;
import dev.teamai.session.SessionCardLinkRequested;
import dev.teamai.session.SessionFilesSettled;
import dev.teamai.session.SessionOverlapContinued;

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

	SessionProjector(AgentSessionRepository sessions, SessionTestRunRepository testRuns,
			ApplicationEventPublisher publisher, HumanWorkRepository humanWork) {
		this.humanWork = humanWork;
		this.sessions = sessions;
		this.testRuns = testRuns;
		this.publisher = publisher;
	}

	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(AgentEventRecorded e) {
		if (e.isHumanWork()) {
			List<String> files = e.changedFiles() == null ? List.of() : e.changedFiles();
			humanWork.upsert(e.memberId(), e.teamId(), String.join("\n", files.stream().distinct().sorted().toList()),
					e.occurredAt());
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
		if (e.changesFile()) {
			sessions.upsertFile(UUID.randomUUID(), session.getId(), e.filePath(), e.occurredAt());
		}
		if (e.changedFiles() != null) {
			if (e.changedFiles().isEmpty()) {
				sessions.deleteFilesBySessionPk(session.getId());
			}
			else {
				sessions.deleteFilesNotIn(session.getId(), e.changedFiles());
				for (String path : e.changedFiles()) {
					sessions.upsertGitFile(UUID.randomUUID(), session.getId(), path, e.occurredAt());
				}
			}
		}
		if (e.changedFiles() != null) {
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

}
