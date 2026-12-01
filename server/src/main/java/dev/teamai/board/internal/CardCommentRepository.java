package dev.teamai.board.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CardCommentRepository extends JpaRepository<CardComment, UUID> {

	List<CardComment> findByCardIdOrderByCreatedAtAsc(UUID cardId);

	List<CardComment> findTop10ByCardIdOrderByCreatedAtDesc(UUID cardId);

	List<CardComment> findTop10ByCardIdAndCreatedAtAfterOrderByCreatedAtDesc(UUID cardId, java.time.Instant after);

	List<CardComment> findByTeamIdAndCreatedAtAfterOrderByCreatedAtDesc(UUID teamId, java.time.Instant after);

}
