package dev.teamai.board.internal;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.session.SessionCardLinkRequested;
import dev.teamai.session.SessionService;

/**
 * SessionStart 이벤트에 실려 온 카드 ID가 같은 팀의 작업 카드일 때만 세션을 연결한다.
 */
@Component
class CardSessionLinker {

	private final WorkCardRepository cards;

	private final SessionService sessions;

	CardSessionLinker(WorkCardRepository cards, SessionService sessions) {
		this.cards = cards;
		this.sessions = sessions;
	}

	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(SessionCardLinkRequested event) {
		cards.findById(event.cardId())
			.filter(card -> card.getTeamId().equals(event.teamId()))
			.ifPresent(card -> sessions.linkCard(event.teamId(), event.sessionPk(), card.getId()));
	}

}
