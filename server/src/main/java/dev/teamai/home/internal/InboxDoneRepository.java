package dev.teamai.home.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface InboxDoneRepository extends JpaRepository<InboxDone, UUID> {

	List<InboxDone> findByMemberId(UUID memberId);

	boolean existsByMemberIdAndItemKey(UUID memberId, String itemKey);

	java.util.Optional<InboxDone> findByMemberIdAndItemKey(UUID memberId, String itemKey);

}
