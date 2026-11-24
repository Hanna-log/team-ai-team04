package dev.teamai.board.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkCardRepository extends JpaRepository<WorkCard, UUID> {

	List<WorkCard> findByTeamIdOrderByCreatedAtAsc(UUID teamId);

}
