package dev.teamai.board.internal;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.board.CardStatus;
import dev.teamai.board.PathPatterns;
import dev.teamai.session.HumanCommitRecorded;
import dev.teamai.session.SessionService;

/**
 * 직접 작업 커밋을 카드에 잇는다. 브랜치 이름의 카드 번호(예: {@code card-12-login})로 같은 팀 카드를 찾고, 없으면 그 팀원이 담당한 진행
 * 중 카드 중 파일 범위가 커밋 파일과 맞는 카드(최근에 바뀐 순 첫 카드)로 찾는다. 둘 다 없으면 카드 없이 둔다.
 */
@Component
class HumanCommitCardLinker {

	static final Pattern CARD_BRANCH = Pattern.compile("(?:^|/)card-(\\d{1,9})(?:-|$)");

	private final WorkCardRepository cards;

	private final SessionService sessions;

	HumanCommitCardLinker(WorkCardRepository cards, SessionService sessions) {
		this.cards = cards;
		this.sessions = sessions;
	}

	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(HumanCommitRecorded e) {
		byBranch(e).or(() -> byScope(e)).ifPresent(card -> sessions.linkCard(e.teamId(), e.sessionPk(), card.getId()));
	}

	private Optional<WorkCard> byBranch(HumanCommitRecorded e) {
		if (e.branch() == null) {
			return Optional.empty();
		}
		Matcher m = CARD_BRANCH.matcher(e.branch());
		if (!m.find()) {
			return Optional.empty();
		}
		return cards.findByTeamIdAndNumber(e.teamId(), Integer.parseInt(m.group(1)));
	}

	private Optional<WorkCard> byScope(HumanCommitRecorded e) {
		if (e.files().isEmpty()) {
			return Optional.empty();
		}
		return cards.findByTeamIdAndStatus(e.teamId(), CardStatus.IN_PROGRESS)
			.stream()
			.filter(c -> e.memberId().equals(c.getAssigneeId()))
			.filter(c -> {
				List<String> scope = c.getFileScope() == null || c.getFileScope().isEmpty() ? List.of()
						: List.of(c.getFileScope().split("\n"));
				return !scope.isEmpty() && e.files().stream().anyMatch(f -> PathPatterns.matchesAny(scope, f));
			})
			.max(Comparator.comparing(WorkCard::getUpdatedAt));
	}

}
