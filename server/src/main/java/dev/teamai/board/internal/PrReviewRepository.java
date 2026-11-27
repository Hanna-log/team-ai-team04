package dev.teamai.board.internal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PrReviewRepository extends JpaRepository<PrReview, UUID> {

	Optional<PrReview> findByTeamIdAndGithubReviewId(UUID teamId, long githubReviewId);

	List<PrReview> findByCardIdOrderBySubmittedAtAsc(UUID cardId);

	List<PrReview> findByTeamIdAndReceivedAtGreaterThanEqual(UUID teamId, Instant since);

}
