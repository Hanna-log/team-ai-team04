package dev.teamai.board.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import dev.teamai.board.CardStatus;

public interface WorkCardRepository extends JpaRepository<WorkCard, UUID> {

	List<WorkCard> findByTeamIdOrderByCreatedAtAsc(UUID teamId);

	Optional<WorkCard> findByTeamIdAndNumber(UUID teamId, int number);

	/** 팀의 다음 카드 번호. 팀별 한 줄을 잠그고 올리므로 동시에 만들어도 겹치지 않는다. */
	@Query(value = """
			insert into card_number_counter (team_id, last_number) values (:teamId, 1)
			on conflict (team_id) do update set last_number = card_number_counter.last_number + 1
			returning last_number""", nativeQuery = true)
	int nextNumber(UUID teamId);

	List<WorkCard> findByTeamIdAndStatus(UUID teamId, CardStatus status);

}
