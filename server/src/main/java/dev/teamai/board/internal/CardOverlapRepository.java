package dev.teamai.board.internal;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CardOverlapRepository extends JpaRepository<CardOverlap, UUID> {

	List<CardOverlap> findByTeamIdAndDetectedAtGreaterThanEqualOrderByDetectedAtAsc(UUID teamId,
			java.time.Instant since);

	List<CardOverlap> findBySourceSessionPk(UUID sourceSessionPk);

	@Query("""
			select o from CardOverlap o
			where o.targetCardId in :cardIds or o.sourceCardId in :cardIds
			order by o.detectedAt desc
			""")
	List<CardOverlap> findTouchingCards(@Param("cardIds") Collection<UUID> cardIds);

}
