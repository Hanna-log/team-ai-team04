package dev.teamai.board.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PrReviewCommentRepository extends JpaRepository<PrReviewComment, UUID> {

	boolean existsByTeamIdAndGithubCommentId(UUID teamId, long githubCommentId);

	List<PrReviewComment> findByCardIdOrderByCreatedAtAsc(UUID cardId);

}
