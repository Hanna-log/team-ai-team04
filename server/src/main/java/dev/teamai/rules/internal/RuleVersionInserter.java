package dev.teamai.rules.internal;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 같은 팀·파일·해시가 동시에 두 번 와도 이벤트 저장을 깨지 않도록 충돌은 조용히 건너뛴다. */
public interface RuleVersionInserter extends JpaRepository<RuleVersion, UUID> {

	@Modifying
	@Query(value = """
			insert into rule_version (id, team_id, path, version_no, content_hash, content, truncated, status,
			                          member_id, member_name, occurred_at, received_at, findings)
			values (:id, :teamId, :path,
			        (select coalesce(max(version_no), 0) + 1 from rule_version where team_id = :teamId and path = :path),
			        :hash, :content, :truncated,
			        case when exists (select 1 from rule_version where team_id = :teamId and path = :path)
			             then 'PENDING' else 'BASELINE' end,
			        :memberId, :memberName, :occurredAt, :receivedAt, :findings)
			on conflict do nothing
			""", nativeQuery = true)
	int insertIfNew(@Param("id") UUID id, @Param("teamId") UUID teamId, @Param("path") String path,
			@Param("hash") String hash, @Param("content") String content, @Param("truncated") boolean truncated,
			@Param("memberId") UUID memberId, @Param("memberName") String memberName,
			@Param("occurredAt") Instant occurredAt, @Param("receivedAt") Instant receivedAt, @Param("findings") String findings);

}
