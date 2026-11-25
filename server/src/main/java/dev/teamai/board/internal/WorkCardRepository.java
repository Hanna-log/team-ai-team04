package dev.teamai.board.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import dev.teamai.board.CardStatus;

public interface WorkCardRepository extends JpaRepository<WorkCard, UUID> {

	List<WorkCard> findByTeamIdOrderByCreatedAtAsc(UUID teamId);

	List<WorkCard> findByTeamIdAndStatus(UUID teamId, CardStatus status);

}
