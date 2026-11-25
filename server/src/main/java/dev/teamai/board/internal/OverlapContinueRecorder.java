package dev.teamai.board.internal;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.session.SessionOverlapContinued;

/**
 * 작업 전 겹침 경고 뒤 계속하기를 카드 활동 기록으로 남긴다. 겹친 두 카드(상대 카드, 내 세션의 카드) 모두에 남긴다. 다른 팀 카드는
 * 무시한다.
 */
@Component
class OverlapContinueRecorder {

	private final WorkCardRepository cards;

	private final CardActivityRepository activities;

	OverlapContinueRecorder(WorkCardRepository cards, CardActivityRepository activities) {
		this.cards = cards;
		this.activities = activities;
	}

	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(SessionOverlapContinued e) {
		WorkCard own = e.cardId() == null ? null
				: cards.findById(e.cardId()).filter(c -> c.getTeamId().equals(e.teamId())).orElse(null);
		for (WorkCard target : cards.findAllById(e.withCardIds())) {
			if (!target.getTeamId().equals(e.teamId()) || (own != null && own.getId().equals(target.getId()))) {
				continue;
			}
			activities.save(new CardActivity(e.teamId(), target.getId(), CardActivity.OVERLAP_CONTINUED, e.memberId(),
					own == null ? null : own.getId(), e.memberId(), e.filePath(), e.occurredAt()));
			if (own != null) {
				activities.save(new CardActivity(e.teamId(), own.getId(), CardActivity.OVERLAP_CONTINUED,
						e.memberId(), target.getId(), target.getAssigneeId(), e.filePath(), e.occurredAt()));
			}
		}
	}

}
