package dev.teamai.session.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HumanEditingRepository extends JpaRepository<HumanEditing, UUID> {

	/** 팀원별 최신 스냅숏 하나만 둔다. 늦게 온 옛 스냅숏은 새 것을 덮지 않는다. */
	@Modifying
	@Query(value = """
			insert into human_editing (member_id, team_id, files, recorded_at)
			values (:memberId, :teamId, :files, :at)
			on conflict (member_id) do update
			set team_id = excluded.team_id, files = excluded.files, recorded_at = excluded.recorded_at
			where human_editing.recorded_at <= excluded.recorded_at
			""", nativeQuery = true)
	int upsert(@Param("memberId") UUID memberId, @Param("teamId") UUID teamId, @Param("files") String files,
			@Param("at") Instant at);

	List<HumanEditing> findByTeamIdAndRecordedAtAfter(UUID teamId, Instant since);

}
