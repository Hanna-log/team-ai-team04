package dev.teamai.board;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import dev.teamai.board.internal.BranchCardFinder;
import dev.teamai.board.internal.CardActivity;
import dev.teamai.board.internal.CardActivityRepository;
import dev.teamai.board.internal.CardDeletion;
import dev.teamai.board.internal.CardOverlapRepository;
import dev.teamai.board.internal.WorkCard;
import dev.teamai.board.internal.WorkCardRepository;
import dev.teamai.session.SessionService;
import dev.teamai.team.AuditLog;
import dev.teamai.team.Caller;
import dev.teamai.team.TeamService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BoardDigestMovesTest {

	private static final Instant NOW = Instant.parse("2026-12-28T02:30:00Z");

	private final WorkCardRepository cards = mock(WorkCardRepository.class);

	private final CardOverlapRepository overlaps = mock(CardOverlapRepository.class);

	private final CardActivityRepository activities = mock(CardActivityRepository.class);

	private final CardDeletion deletion = mock(CardDeletion.class);

	private final TeamService teams = mock(TeamService.class);

	private final SessionService sessions = mock(SessionService.class);

	private final AuditLog audit = mock(AuditLog.class);

	private final BranchCardFinder branchFinder = mock(BranchCardFinder.class);

	private final BoardService board = new BoardService(cards, overlaps, activities, teams, sessions,
			Optional.of(Clock.fixed(NOW, ZoneOffset.UTC)), branchFinder, deletion, audit);

	@Test
	void syncGitHubIssueRecordsDoneActivityWhenIssueCloses() {
		UUID teamId = UUID.randomUUID();
		WorkCard card = new WorkCard(teamId, 124, "GitHub 이슈로 가져온 작업", null, null, null, "", NOW.minusSeconds(3600));
		GitHubIssue openIssue = new GitHubIssue(501L, 9001L, 108, "[알림01] 알림 모델", "open", List.of("SB-14-KSJ"),
				"https://github.com/org/repo/issues/108", NOW.minusSeconds(1800));
		card.linkGitHubIssue(openIssue);
		card.moveTo(CardStatus.IN_REVIEW, NOW.minusSeconds(600));

		when(cards.findByTeamIdAndGithubIssueRepositoryIdAndGithubIssueNumber(teamId, 501L, 108))
			.thenReturn(Optional.of(card));
		when(teams.members(teamId)).thenReturn(List.of());
		when(sessions.listByCards(any(), any(), any())).thenReturn(java.util.Map.of());
		when(sessions.changedFilesByCards(any(), any())).thenReturn(java.util.Map.of());

		GitHubIssue closedIssue = new GitHubIssue(501L, 9001L, 108, "[알림01] 알림 모델", "closed", List.of("SB-14-KSJ"),
				"https://github.com/org/repo/issues/108", NOW);
		board.syncGitHubIssue(new Caller(Caller.Kind.INTEGRATION, teamId, null, null), closedIssue);

		ArgumentCaptor<CardActivity> saved = ArgumentCaptor.forClass(CardActivity.class);
		verify(activities).save(saved.capture());
		assertThat(saved.getValue().getKind()).isEqualTo(CardActivity.STATUS_CHANGED);
		assertThat(saved.getValue().getFromStatus()).isEqualTo("IN_REVIEW");
		assertThat(saved.getValue().getToStatus()).isEqualTo("DONE");
		assertThat(card.shownStatus()).isEqualTo(CardStatus.DONE);
	}

	@Test
	void statusChangesSinceRollsUpMultipleMovesAndReflectsDoneCard() {
		UUID teamId = UUID.randomUUID();
		WorkCard doneWithActivity = new WorkCard(teamId, 124, "[알림01] 알림", null, null, null, "", NOW.minusSeconds(3600));
		doneWithActivity.moveTo(CardStatus.DONE, NOW.minusSeconds(60));

		WorkCard doneMissingActivity = new WorkCard(teamId, 169, "[콘텐츠01] 콘텐츠", null, null, null, "",
				NOW.minusSeconds(3600));
		doneMissingActivity.linkGitHubIssue(new GitHubIssue(501L, 9002L, 53, "[콘텐츠01] 콘텐츠", "closed", List.of(),
				"https://github.com/org/repo/issues/53", NOW));

		WorkCard roundTrip = new WorkCard(teamId, 131, "[DM02] 대화방", null, null, null, "", NOW.minusSeconds(3600));
		roundTrip.moveTo(CardStatus.IN_PROGRESS, NOW.minusSeconds(30));

		Instant since = NOW.minusSeconds(86400);
		when(activities.findByTeamIdAndKindAndOccurredAtGreaterThanEqualOrderByOccurredAtAsc(teamId,
				CardActivity.STATUS_CHANGED, since))
			.thenReturn(List.of(
					CardActivity.statusChanged(teamId, doneWithActivity.getId(), null, "TODO", "IN_PROGRESS",
							NOW.minusSeconds(300)),
					CardActivity.statusChanged(teamId, doneWithActivity.getId(), null, "IN_PROGRESS", "IN_REVIEW",
							NOW.minusSeconds(200)),
					CardActivity.statusChanged(teamId, doneWithActivity.getId(), null, "IN_REVIEW", "DONE",
							NOW.minusSeconds(100)),
					CardActivity.statusChanged(teamId, doneMissingActivity.getId(), null, "TODO", "IN_REVIEW",
							NOW.minusSeconds(150)),
					CardActivity.statusChanged(teamId, roundTrip.getId(), null, "IN_PROGRESS", "IN_REVIEW",
							NOW.minusSeconds(90)),
					CardActivity.statusChanged(teamId, roundTrip.getId(), null, "IN_REVIEW", "IN_PROGRESS",
							NOW.minusSeconds(50))));
		when(cards.findAllById(any())).thenReturn(List.of(doneWithActivity, doneMissingActivity, roundTrip));

		List<BoardDigest.CardMove> moves = board.statusChangesSince(teamId, since);
		assertThat(moves).hasSize(2);
		assertThat(moves.get(0)).satisfies(m -> {
			assertThat(m.number()).isEqualTo(124);
			assertThat(m.from()).isEqualTo(CardStatus.TODO);
			assertThat(m.to()).isEqualTo(CardStatus.DONE);
		});
		assertThat(moves.get(1)).satisfies(m -> {
			assertThat(m.number()).isEqualTo(169);
			assertThat(m.from()).isEqualTo(CardStatus.TODO);
			assertThat(m.to()).isEqualTo(CardStatus.DONE);
		});
	}

}
