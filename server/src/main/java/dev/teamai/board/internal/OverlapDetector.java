package dev.teamai.board.internal;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.board.CardStatus;
import dev.teamai.board.PathPatterns;
import dev.teamai.session.SessionFilesSettled;
import dev.teamai.session.SessionService;

/**
 * 세션의 바뀐 파일이 정해지면 같은 팀 다른 팀원의 진행 중 카드와 비교해 겹침 기록을 새로 맞춘다. 비교 기준은 카드 담당자가
 * 아니라 세션을 기록한 팀원이다. 카드 쪽은 건드릴 파일 범위(경로 패턴)와 그 카드에 연결된 세션의 바뀐 파일을 본다.
 */
@Component
class OverlapDetector {

	private final WorkCardRepository cards;

	private final CardOverlapRepository overlaps;

	private final SessionService sessions;

	private final Clock clock;

	OverlapDetector(WorkCardRepository cards, CardOverlapRepository overlaps, SessionService sessions,
			Optional<Clock> clock) {
		this.cards = cards;
		this.overlaps = overlaps;
		this.sessions = sessions;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(SessionFilesSettled e) {
		Map<UUID, CardOverlap> existing = overlaps.findBySourceSessionPk(e.sessionPk())
			.stream()
			.collect(Collectors.toMap(CardOverlap::getTargetCardId, Function.identity()));
		Map<UUID, List<String>> found = detect(e);
		existing.forEach((cardId, row) -> {
			if (!found.containsKey(cardId)) {
				overlaps.delete(row);
			}
		});
		found.forEach((cardId, files) -> {
			String joined = String.join("\n", files);
			CardOverlap row = existing.get(cardId);
			if (row == null) {
				WorkCard target = cards.getReferenceById(cardId);
				overlaps.save(new CardOverlap(e.teamId(), e.sessionPk(), e.memberId(), e.cardId(), cardId,
						target.getAssigneeId(), joined, clock.instant()));
			}
			else if (!row.getFiles().equals(joined)) {
				row.refresh(e.cardId(), joined, clock.instant());
			}
		});
	}

	private Map<UUID, List<String>> detect(SessionFilesSettled e) {
		List<String> changed = e.changedFiles().stream().map(PathPatterns::normalize).filter(f -> !f.isEmpty())
			.distinct().sorted().toList();
		if (changed.isEmpty()) {
			return Map.of();
		}
		List<WorkCard> targets = cards.findByTeamIdAndStatus(e.teamId(), CardStatus.IN_PROGRESS)
			.stream()
			.filter(c -> c.getAssigneeId() != null && !c.getAssigneeId().equals(e.memberId()))
			.filter(c -> !c.getId().equals(e.cardId()))
			.toList();
		if (targets.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Set<String>> cardFiles = sessions.changedFilesByCards(e.teamId(),
				targets.stream().map(WorkCard::getId).toList());
		Map<UUID, List<String>> result = new LinkedHashMap<>();
		for (WorkCard card : targets) {
			List<String> scope = card.getFileScope().isEmpty() ? List.of() : List.of(card.getFileScope().split("\n"));
			Set<String> touched = cardFiles.getOrDefault(card.getId(), Set.of());
			List<String> hit = changed.stream()
				.filter(f -> PathPatterns.matchesAny(scope, f) || touched.contains(f))
				.toList();
			if (!hit.isEmpty()) {
				result.put(card.getId(), hit);
			}
		}
		return result;
	}

}
