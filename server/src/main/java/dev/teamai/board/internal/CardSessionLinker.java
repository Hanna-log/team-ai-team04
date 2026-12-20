package dev.teamai.board.internal;

import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.session.SessionBranchLinkRequested;
import dev.teamai.session.SessionCardLinkRequested;
import dev.teamai.session.SessionService;

/**
 * SessionStart 이벤트에 실려 온 카드 ID가 같은 팀의 작업 카드일 때만 세션을 연결한다. 카드 ID 없이 브랜치가 오면 브랜치로 찾은 카드에 연결한다.
 */
@Component
class CardSessionLinker {

	private final WorkCardRepository cards;

	private final SessionService sessions;

	private final BranchCardFinder branchCards;

	private final IssueCardStarter starter;

	CardSessionLinker(WorkCardRepository cards, SessionService sessions, BranchCardFinder branchCards,
			IssueCardStarter starter) {
		this.cards = cards;
		this.sessions = sessions;
		this.branchCards = branchCards;
		this.starter = starter;
	}

	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(SessionCardLinkRequested event) {
		cards.findById(event.cardId())
			.filter(card -> card.getTeamId().equals(event.teamId()))
			.ifPresent(card -> link(event.teamId(), event.sessionPk(), card));
	}

	/** 카드 없이 열린 세션은 브랜치(카드 번호 또는 팀 정규식의 이슈 번호)로 찾은 카드에 연결한다. 이미 연결된 세션은 바꾸지 않는다. */
	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(SessionBranchLinkRequested event) {
		branchCards.find(event.teamId(), event.branch())
			.ifPresent(card -> link(event.teamId(), event.sessionPk(), card));
	}

	private void link(UUID teamId, UUID sessionPk, WorkCard card) {
		sessions.linkCard(teamId, sessionPk, card.getId()).ifPresent(memberId -> starter.start(card, memberId));
	}

}
