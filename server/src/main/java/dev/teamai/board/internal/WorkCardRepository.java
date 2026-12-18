package dev.teamai.board.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WorkCard> findByIdAndTeamId(UUID id, UUID teamId);

	Optional<WorkCard> findByTeamIdAndGithubIssueRepositoryIdAndGithubIssueNumber(
			UUID teamId, long repositoryId, int issueNumber);

	/** 이 저장소의 이슈와 연결된 카드 중 이슈 상태가 {@code state}인 것. */
	List<WorkCard> findByTeamIdAndGithubIssueRepositoryIdAndGithubIssueState(UUID teamId, long repositoryId,
			String state);

	/** 카드가 아직 없는 이슈의 가져오기도 팀 트랜잭션 하나씩 처리한다. */
	@Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(cast(:teamId as text), 0))", nativeQuery = true)
	int lockGitHubLinks(UUID teamId);

	List<WorkCard> findByTeamIdAndStatus(UUID teamId, CardStatus status);

	List<WorkCard> findByTeamIdAndAssigneeId(UUID teamId, UUID assigneeId);

}
