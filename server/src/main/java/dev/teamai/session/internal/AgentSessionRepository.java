package dev.teamai.session.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AgentSessionRepository extends JpaRepository<AgentSession, UUID> {

	/** 동시에 들어온 첫 이벤트끼리 경쟁해도 세션이 하나만 생기도록 ON CONFLICT로 만든다. */
	@Modifying
	@Query(value = """
			insert into agent_session (id, team_id, member_id, session_id, agent, started_at, last_event_at)
			values (:id, :teamId, :memberId, :sessionId, :agent, :at, :at)
			on conflict (member_id, session_id) do nothing
			""", nativeQuery = true)
	int insertIfAbsent(@Param("id") UUID id, @Param("teamId") UUID teamId, @Param("memberId") UUID memberId,
			@Param("sessionId") String sessionId, @Param("agent") String agent, @Param("at") Instant at);

	/** AI 세션 중 커밋 판정용: 같은 팀원의 끝나지 않은 AI 세션 중 {@code since} 뒤에 움직인 것. */
	List<AgentSession> findByMemberIdAndClosedFalseAndAgentNotAndLastEventAtAfter(UUID memberId, String agent,
			Instant since);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from AgentSession s where s.memberId = :memberId and s.sessionId = :sessionId")
	Optional<AgentSession> lockByMemberAndSessionId(@Param("memberId") UUID memberId,
			@Param("sessionId") String sessionId);

	Optional<AgentSession> findByMemberIdAndSessionId(UUID memberId, String sessionId);

	boolean existsBySessionIdAndTeamIdNot(String sessionId, UUID teamId);

	List<AgentSession> findByTeamIdAndLastEventAtGreaterThanEqualOrderByLastEventAtAsc(UUID teamId,
			Instant since);

	List<AgentSession> findByTeamIdOrderByLastEventAtDesc(UUID teamId, Limit limit);

	List<AgentSession> findByTeamIdAndClosedFalseAndLastEventAtAfterOrderByLastEventAtDesc(UUID teamId, Instant since);

	List<AgentSession> findByTeamIdAndMemberIdOrderByLastEventAtDesc(UUID teamId, UUID memberId, Limit limit);

	List<AgentSession> findByTeamIdAndCardIdInOrderByLastEventAtDesc(UUID teamId, Collection<UUID> cardIds);

	/** 지운 카드에서 세션을 떼어 낸다. 카드를 지우기 전에 바로 DB에 반영한다. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(value = "update agent_session set card_id = null where team_id = :teamId and card_id = :cardId",
			nativeQuery = true)
	int unlinkCard(@Param("teamId") UUID teamId, @Param("cardId") UUID cardId);

	@Modifying
	@Query(value = """
			insert into session_file (id, session_pk, path, change_count, last_changed_at, last_changed_order)
			values (:id, :sessionPk, :path, 1, :at, :order)
			on conflict (session_pk, path) do update
			set change_count = session_file.change_count + 1,
			    last_changed_at = greatest(session_file.last_changed_at, excluded.last_changed_at),
			    last_changed_order = greatest(session_file.last_changed_order, excluded.last_changed_order)
			""", nativeQuery = true)
	int upsertFile(@Param("id") UUID id, @Param("sessionPk") UUID sessionPk, @Param("path") String path,
			@Param("at") Instant at, @Param("order") BigDecimal order);

	@Modifying
	@Query(value = """
			insert into session_file (id, session_pk, path, change_count, last_changed_at, last_changed_order)
			values (:id, :sessionPk, :path, 1, :at, :order)
			on conflict (session_pk, path) do update
			set last_changed_at = greatest(session_file.last_changed_at, excluded.last_changed_at),
			    last_changed_order = greatest(session_file.last_changed_order, excluded.last_changed_order)
			""", nativeQuery = true)
	int upsertGitFile(@Param("id") UUID id, @Param("sessionPk") UUID sessionPk, @Param("path") String path,
			@Param("at") Instant at, @Param("order") BigDecimal order);

	@Modifying
	@Query("update SessionFile f set f.changeCount = f.changeCount + 1 where f.sessionPk = :sessionPk and f.path = :path")
	int countEditOfRetainedFile(@Param("sessionPk") UUID sessionPk, @Param("path") String path);

	@Modifying
	@Query("delete from SessionFile f where f.sessionPk = :sessionPk and f.lastChangedOrder <= :order")
	int deleteFilesThrough(@Param("sessionPk") UUID sessionPk, @Param("order") BigDecimal order);

	@Modifying
	@Query("""
			delete from SessionFile f
			where f.sessionPk = :sessionPk and f.lastChangedOrder <= :order and f.path not in :paths
			""")
	int deleteFilesNotInThrough(@Param("sessionPk") UUID sessionPk, @Param("paths") Collection<String> paths,
			@Param("order") BigDecimal order);

	@Query("select f from SessionFile f where f.sessionPk in :sessionPks order by f.lastChangedAt desc")
	List<SessionFile> findFiles(@Param("sessionPks") Collection<UUID> sessionPks);

	@Query("select t from SessionTestRun t where t.sessionPk in :sessionPks order by t.occurredAt asc")
	List<SessionTestRun> findTestRuns(@Param("sessionPks") Collection<UUID> sessionPks);

}
