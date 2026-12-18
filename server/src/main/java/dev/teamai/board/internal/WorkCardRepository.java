package dev.teamai.board.internal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

	/**
	 * 할 일인 이슈 카드를 작업 시작으로 옮긴다. 시작한 팀원을 카드에 남겨 겹침 검사의 상대가 되게 한다. 이미 시작한 카드면 0.
	 */
	@Modifying
	@Query("""
			update WorkCard c set c.status = dev.teamai.board.CardStatus.IN_PROGRESS, c.assigneeId = :memberId, c.updatedAt = :now
			where c.id = :cardId and c.status = dev.teamai.board.CardStatus.TODO and c.githubIssue.state = 'open'""")
	int startIssueCard(@Param("cardId") UUID cardId, @Param("memberId") UUID memberId, @Param("now") Instant now);

	/** 카드가 아직 없는 이슈의 가져오기도 팀 트랜잭션 하나씩 처리한다. */
	@Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(cast(:teamId as text), 0))", nativeQuery = true)
	int lockGitHubLinks(UUID teamId);

	List<WorkCard> findByTeamIdAndStatus(UUID teamId, CardStatus status);

	List<WorkCard> findByTeamIdAndAssigneeId(UUID teamId, UUID assigneeId);

}
