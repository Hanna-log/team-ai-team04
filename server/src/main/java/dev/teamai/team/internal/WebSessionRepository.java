package dev.teamai.team.internal;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WebSessionRepository extends JpaRepository<WebSession, UUID> {

	Optional<WebSession> findByTokenHash(String tokenHash);

	@Modifying
	@Query("delete from WebSession s where s.tokenHash = :hash")
	int deleteByTokenHash(@Param("hash") String tokenHash);

	@Modifying
	@Query("delete from WebSession s where s.memberId = :memberId")
	int deleteByMemberId(@Param("memberId") UUID memberId);

	@Modifying
	@Query("delete from WebSession s where s.teamId = :teamId and s.memberId is null")
	int deleteTeamKeySessions(@Param("teamId") UUID teamId);

	@Modifying
	@Query("delete from WebSession s where s.teamId = :teamId")
	int deleteByTeamId(@Param("teamId") UUID teamId);

	/** 이 IP 앞부분에서 {@code since} 뒤에 웹 로그인한 팀(틀린 키 잠금 감사 기록용). */
	@Query("select distinct s.teamId from WebSession s where s.ipPrefix = :ipPrefix and s.createdAt >= :since")
	java.util.List<UUID> teamsLoggedInFrom(@Param("ipPrefix") String ipPrefix, @Param("since") java.time.Instant since);

}
