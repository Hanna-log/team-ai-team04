package dev.teamai.ingest.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AgentEventRepository extends JpaRepository<AgentEvent, UUID> {

	interface Receipt {
		UUID getMemberId();

		String getSignal();

		Instant getReceivedAt();
	}

	// 과거 Git 작업과 진단은 동일한 형식으로 저장됐다. 해당 행은 판별 불가로 남긴다.
	@Query(value = """
			select member_id as "memberId", signal, max(received_at) as "receivedAt" from (
				select member_id, received_at, case
					when event_type = 'SetupCheck' then 'diagnostic'
					when event_type = 'HumanWork' and agent = 'git' then 'git'
					when event_type = 'HumanWork' and session_id = 'ide-editing'
						and (agent = 'intellij' or client_event_id like 'ide-%') then 'intellij'
					when event_type <> 'HumanWork' and agent in ('claude-code', 'codex', 'antigravity') then 'ai'
					else 'unknown'
				end as signal
				from agent_event
				where team_id = :teamId and member_id in (:memberIds)
			) receipts group by member_id, signal
			""", nativeQuery = true)
	List<Receipt> recordReceipts(UUID teamId, List<UUID> memberIds);

	boolean existsByMemberIdAndClientEventId(UUID memberId, String clientEventId);

	List<AgentEvent> findByMemberIdOrderByReceivedAtDesc(UUID memberId, Limit limit);

	List<AgentEvent> findByMemberIdAndSessionIdAndEventTypeNotOrderByOccurredAtAscReceivedAtAsc(UUID memberId,
			String sessionId, String eventType);

}
