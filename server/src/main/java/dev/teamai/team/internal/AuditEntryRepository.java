package dev.teamai.team.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuditEntryRepository extends JpaRepository<AuditEntry, UUID> {

	List<AuditEntry> findByTeamIdOrderByAtDescSeqDesc(UUID teamId, Limit limit);

	List<AuditEntry> findByTeamIdAndActionOrderByAtDescSeqDesc(UUID teamId, String action, Limit limit);

	@Modifying
	@Query("delete from AuditEntry a where a.at < :cutoff")
	int deleteOlderThan(@Param("cutoff") Instant cutoff);

}
