package dev.teamai.ingest.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentEventRepository extends JpaRepository<AgentEvent, UUID> {

	boolean existsByMemberIdAndClientEventId(UUID memberId, String clientEventId);

	List<AgentEvent> findByMemberIdOrderByReceivedAtDesc(UUID memberId, Limit limit);

	List<AgentEvent> findByMemberIdAndSessionIdOrderByOccurredAtAscReceivedAtAsc(UUID memberId, String sessionId);

}
