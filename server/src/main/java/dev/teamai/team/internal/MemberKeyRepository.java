package dev.teamai.team.internal;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberKeyRepository extends JpaRepository<MemberKey, UUID> {

	Optional<MemberKey> findByKeyHashAndRevokedAtIsNull(String keyHash);

	List<MemberKey> findByMemberIdAndRevokedAtIsNull(UUID memberId);

	List<MemberKey> findByMemberIdInAndRevokedAtIsNull(Collection<UUID> memberIds);

}
