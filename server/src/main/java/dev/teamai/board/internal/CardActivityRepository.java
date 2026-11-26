package dev.teamai.board.internal;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CardActivityRepository extends JpaRepository<CardActivity, UUID> {

	List<CardActivity> findByTeamIdAndKindAndOccurredAtGreaterThanEqualOrderByOccurredAtAsc(UUID teamId, String kind,
			java.time.Instant since);

	List<CardActivity> findByCardIdInOrderByOccurredAtDesc(Collection<UUID> cardIds);

	List<CardActivity> findByCardIdAndKindOrderByOccurredAtAsc(UUID cardId, String kind);

}
