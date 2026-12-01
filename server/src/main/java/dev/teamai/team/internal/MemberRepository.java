package dev.teamai.team.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, UUID> {

	List<Member> findByTeamIdOrderByCreatedAtAsc(UUID teamId);

	boolean existsByTeamIdAndNameAndRemovedAtIsNull(UUID teamId, String name);

}
