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

}
