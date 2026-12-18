package dev.teamai.board.internal;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import dev.teamai.board.CardStatus;

/**
 * GitHub 이슈 카드는 손으로 옮기지 않으므로, 그 이슈로 AI 세션이나 직접 작업 커밋이 처음 들어오면 할 일에서 진행 중으로 옮긴다. 리뷰 중과 완료는
 * 정기 동기화가 PR과 이슈 상태로 맞춘다.
 */
@Component
class IssueCardStarter {

	private final WorkCardRepository cards;

	private final CardActivityRepository activities;

	private final Clock clock;

	IssueCardStarter(WorkCardRepository cards, CardActivityRepository activities, Optional<Clock> clock) {
		this.cards = cards;
		this.activities = activities;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	void start(WorkCard card, UUID memberId) {
		if (card.getGitHubIssue() == null || card.getStatus() != CardStatus.TODO) {
			return;
		}
		Instant now = clock.instant();
		if (cards.startIssueCard(card.getId(), memberId, now) > 0) {
			activities.save(CardActivity.statusChanged(card.getTeamId(), card.getId(), memberId, CardStatus.TODO.name(),
					CardStatus.IN_PROGRESS.name(), now));
		}
	}

}
