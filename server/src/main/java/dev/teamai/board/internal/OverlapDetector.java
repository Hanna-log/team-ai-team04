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

	private final dev.teamai.team.TeamService teams;

	OverlapDetector(WorkCardRepository cards, CardOverlapRepository overlaps, SessionService sessions,
			dev.teamai.team.TeamService teams, Optional<Clock> clock) {
		this.teams = teams;
		this.cards = cards;
		this.overlaps = overlaps;
		this.sessions = sessions;
		this.clock = clock.orElse(Clock.systemUTC());
	}

	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(SessionFilesSettled e) {
		Map<String, CardOverlap> existing = overlaps.findBySourceSessionPk(e.sessionPk())
			.stream()
			.collect(Collectors.toMap(CardOverlap::targetKey, Function.identity()));
		Map<String, Hit> found = detect(e);
		existing.forEach((key, row) -> {
			if (!found.containsKey(key)) {
				overlaps.delete(row);
			}
		});
		found.forEach((key, hit) -> {
			String joined = String.join("\n", hit.files());
			CardOverlap row = existing.get(key);
			if (row == null) {
				overlaps.save(hit.cardId() == null
						? CardOverlap.withHumanWork(e.teamId(), e.sessionPk(), e.memberId(), e.cardId(),
								hit.memberId(), joined, clock.instant())
						: new CardOverlap(e.teamId(), e.sessionPk(), e.memberId(), e.cardId(), hit.cardId(),
								hit.memberId(), joined, clock.instant()));
			}
			else if (!row.getFiles().equals(joined)) {
				row.refresh(e.cardId(), joined, clock.instant());
			}
		});
	}

	/** 겹친 상대 하나. {@code cardId}가 {@code null}이면 그 팀원의 직접 작업이다. */
	private record Hit(UUID cardId, UUID memberId, List<String> files) {
	}

	private Map<String, Hit> detect(SessionFilesSettled e) {
		List<String> changed = e.changedFiles().stream().map(PathPatterns::normalize)
			.filter(f -> !f.isEmpty() && !PathPatterns.isIgnoredForOverlap(f)).distinct().sorted().toList();
		if (changed.isEmpty()) {
			return Map.of();
		}
		List<WorkCard> targets = cards.findByTeamIdAndStatus(e.teamId(), CardStatus.IN_PROGRESS)
			.stream()
			.filter(c -> c.getAssigneeId() != null && !c.getAssigneeId().equals(e.memberId()))
			.filter(c -> !c.getId().equals(e.cardId()))
			.toList();
		Map<String, Hit> result = new LinkedHashMap<>();
		Map<UUID, Set<String>> cardFiles = sessions.changedFilesByCards(e.teamId(),
				targets.stream().map(WorkCard::getId).toList());
		Map<UUID, Set<String>> cardHitsByMember = new java.util.HashMap<>();
		for (WorkCard card : targets) {
			List<String> scope = card.getFileScope().isEmpty() ? List.of() : List.of(card.getFileScope().split("\n"));
			Set<String> touched = cardFiles.getOrDefault(card.getId(), Set.of());
			List<String> hit = changed.stream()
				.filter(f -> PathPatterns.matchesAny(scope, f) || touched.contains(f))
				.toList();
			if (!hit.isEmpty()) {
				result.put("card:" + card.getId(), new Hit(card.getId(), card.getAssigneeId(), hit));
				cardHitsByMember.computeIfAbsent(card.getAssigneeId(), k -> new java.util.HashSet<>()).addAll(hit);
			}
		}
		// 나간 팀원(team/01)의 직접 작업은 겹침 상대가 아니다.
		Set<UUID> active = new java.util.HashSet<>(
				teams.activeMembers(e.teamId()).stream().map(dev.teamai.team.MemberInfo::id).toList());
		// 직접 작업: 같은 파일이 그 팀원의 카드 겹침으로 이미 잡혔으면(AI 훅이 보낸 파일 등) 두 번 세지 않는다.
		sessions.recentHumanWork(e.teamId()).forEach((memberId, files) -> {
			if (memberId.equals(e.memberId()) || !active.contains(memberId)) {
				return;
			}
			Set<String> already = cardHitsByMember.getOrDefault(memberId, Set.of());
			List<String> hit = changed.stream().filter(files::contains).filter(f -> !already.contains(f)).toList();
			if (!hit.isEmpty()) {
				result.put("human:" + memberId, new Hit(null, memberId, hit));
			}
		});
		return result;
	}

}
