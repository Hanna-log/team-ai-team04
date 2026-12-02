package dev.teamai.team.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MemberRepository extends JpaRepository<Member, UUID> {

	List<Member> findByTeamIdOrderByCreatedAtAsc(UUID teamId);

	boolean existsByTeamIdAndNameAndRemovedAtIsNull(UUID teamId, String name);

	/** 삭제 예정이 아닌 팀의 팀원만(키 확인 때 팀원·팀을 한 번에 읽는다, ops/01). */
	@Query("select m from Member m, Team t where m.id = :id and t.id = m.teamId and t.deletionScheduledAt is null")
	Optional<Member> findInActiveTeam(@Param("id") UUID id);

}
