package dev.teamai.board;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.teamai.board.internal.WorkCard;
import dev.teamai.board.internal.WorkCardRepository;
import dev.teamai.session.ActiveWork;
import dev.teamai.session.SessionService;
import dev.teamai.team.MemberInfo;
import dev.teamai.team.TeamService;

/**
 * 알림용: 팀원 한 명이 건드린 파일이 같은 팀 다른 팀원의 무엇과 겹치는지 찾는다. 출처(AI 세션, IDE 편집 중, 직접 커밋)와 상관없이
 * 같은 규칙으로 본다. 상대는 진행 중 카드(건드릴 파일 범위·연결된 세션 파일), 카드 없는 AI 세션, 직접 작업이다. 호출자 검증은 부르는
 * 쪽이 맡는다.
 */
@Service
@Transactional(readOnly = true)
public class OverlapTargets {

	/**
	 * 겹친 상대 하나.
	 * @param cardId 상대 카드(없으면 카드 없는 AI 세션이나 직접 작업)
	 * @param scopeOnly 카드의 건드릴 파일 범위로만 겹침(실제로 고친 파일은 아님)
	 * @param humanWork 상대가 직접 작업(IDE 편집 중·git)
	 */
	public record Target(UUID memberId, UUID cardId, Integer cardNumber, String cardTitle, boolean scopeOnly,
			boolean humanWork, List<String> files) {
	}

	private final WorkCardRepository cards;

	private final SessionService sessions;

	private final TeamService teams;

	OverlapTargets(WorkCardRepository cards, SessionService sessions, TeamService teams) {
		this.teams = teams;
		this.cards = cards;
		this.sessions = sessions;
	}

	/** 알림 문구용 카드 번호와 제목. 다른 팀 카드는 없는 것으로 본다. */
	public record CardRef(UUID id, int number, String title) {
	}

	public java.util.Optional<CardRef> card(UUID teamId, UUID cardId) {
		if (cardId == null) {
			return java.util.Optional.empty();
		}
		return cards.findById(cardId)
			.filter(c -> c.getTeamId().equals(teamId))
			.map(c -> new CardRef(c.getId(), c.getNumber(), c.shownTitle()));
	}

	public List<Target> find(UUID teamId, UUID memberId, UUID ownCardId, Collection<String> touched) {
		List<String> changed = touched.stream().map(PathPatterns::normalize)
			.filter(f -> !f.isEmpty() && !PathPatterns.isIgnoredForOverlap(f)).distinct().sorted().toList();
		if (changed.isEmpty()) {
			return List.of();
		}
		List<WorkCard> targets = cards.findByTeamIdAndStatus(teamId, CardStatus.IN_PROGRESS)
			.stream()
			.filter(c -> c.getAssigneeId() != null && !c.getAssigneeId().equals(memberId))
			.filter(c -> !c.getId().equals(ownCardId))
			.toList();
		Map<UUID, Set<String>> cardFiles = sessions.changedFilesByCards(teamId,
				targets.stream().map(WorkCard::getId).toList());
		List<Target> result = new ArrayList<>();
		Map<UUID, Set<String>> covered = new java.util.HashMap<>();
		for (WorkCard card : targets) {
			List<String> scope = card.getFileScope().isEmpty() ? List.of() : List.of(card.getFileScope().split("\n"));
			Set<String> real = cardFiles.getOrDefault(card.getId(), Set.of());
			List<String> hit = changed.stream().filter(f -> PathPatterns.matchesAny(scope, f) || real.contains(f)).toList();
			if (!hit.isEmpty()) {
				boolean scopeOnly = hit.stream().noneMatch(real::contains);
				result.add(new Target(card.getAssigneeId(), card.getId(), card.getNumber(), card.shownTitle(), scopeOnly,
						false, hit));
				covered.computeIfAbsent(card.getAssigneeId(), k -> new HashSet<>()).addAll(hit);
			}
		}
		// 카드로 이미 잡힌 파일은 두 번 세지 않는다.
		Map<UUID, Set<String>> aiFiles = new java.util.LinkedHashMap<>();
		Map<UUID, Set<String>> humanFiles = new java.util.LinkedHashMap<>();
		for (ActiveWork w : sessions.activeWork(teamId)) {
			if (w.memberId().equals(memberId) || (!w.humanWork() && w.cardId() != null)) {
				continue;
			}
			(w.humanWork() ? humanFiles : aiFiles).computeIfAbsent(w.memberId(), k -> new HashSet<>()).addAll(w.files());
		}
		addLoose(result, aiFiles, covered, changed, false);
		addLoose(result, humanFiles, covered, changed, true);
		// 나간 팀원(team/01)은 겹침 상대가 아니다.
		Set<UUID> active = new HashSet<>(teams.activeMembers(teamId).stream().map(MemberInfo::id).toList());
		result.removeIf(t -> !active.contains(t.memberId()));
		return result;
	}

	private static void addLoose(List<Target> result, Map<UUID, Set<String>> byMember, Map<UUID, Set<String>> covered,
			List<String> changed, boolean human) {
		byMember.forEach((member, files) -> {
			Set<String> already = covered.computeIfAbsent(member, k -> new HashSet<>());
			List<String> hit = changed.stream().filter(files::contains).filter(f -> !already.contains(f)).toList();
			if (!hit.isEmpty()) {
				already.addAll(hit);
				result.add(new Target(member, null, null, null, false, human, hit));
			}
		});
	}

}
