package dev.teamai.rules.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RuleVersionRepository extends JpaRepository<RuleVersion, UUID> {

	boolean existsByTeamIdAndPathAndContentHash(UUID teamId, String path, String contentHash);

	@Query("select coalesce(max(v.versionNo), 0) from RuleVersion v where v.teamId = :teamId and v.path = :path")
	int maxVersion(@Param("teamId") UUID teamId, @Param("path") String path);

	List<RuleVersion> findByTeamIdOrderByPathAscVersionNoAsc(UUID teamId);

	List<RuleVersion> findByTeamIdAndPathOrderByVersionNoAsc(UUID teamId, String path);

	List<RuleVersion> findByTeamIdAndStatusOrderByOccurredAtDesc(UUID teamId, String status);

}
